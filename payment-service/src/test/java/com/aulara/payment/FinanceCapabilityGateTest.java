package com.aulara.payment;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.payment.client.DomainGateway;
import com.aulara.payment.controller.ChargeController;
import com.aulara.payment.controller.FinanceController;
import com.aulara.payment.controller.ReceiptController;
import com.aulara.payment.controller.ReceivablesController;
import com.aulara.payment.domain.entity.Receipt;
import com.aulara.payment.exception.GlobalExceptionHandler;
import com.aulara.payment.service.AllocationService;
import com.aulara.payment.service.BalanceService;
import com.aulara.payment.service.ChargeService;
import com.aulara.payment.service.FinanceService;
import com.aulara.payment.service.ReceiptService;
import com.aulara.payment.service.TenantResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Who reaches the operational finance endpoints (charges, balances, debtors, receipts), with the capability model off
 * (every staff-level role, exactly as before) and on (only the capability each endpoint names). Runs the real
 * controllers and the real {@link CapabilityGuard}; the services behind them are mocked, so this proves the gate, not
 * the money. A gate that passes answers 200 (or 404 for the receipt the mock does not know), never 403.
 */
class FinanceCapabilityGateTest {

    private final ChargeService charges = mock(ChargeService.class);
    private final AllocationService allocation = mock(AllocationService.class);
    private final BalanceService balances = mock(BalanceService.class);
    private final DomainGateway domain = mock(DomainGateway.class);
    private final TenantResolver tenant = mock(TenantResolver.class);
    private final FinanceService finance = mock(FinanceService.class);
    private final ReceiptService receipts = mock(ReceiptService.class);

    @AfterEach
    void clear() {
        CurrentUserContext.clear();
    }

    private MockMvc mvc(boolean capabilities) {
        CapabilityGuard guard = new CapabilityGuard(capabilities);
        return MockMvcBuilders.standaloneSetup(
                        new ChargeController(charges, allocation, guard),
                        new ReceivablesController(balances, domain, tenant, guard),
                        new FinanceController(finance, guard),
                        new ReceiptController(receipts, domain, guard))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static void as(Role role, Capability... capabilities) {
        CurrentUserContext.set(new CurrentUser(5L, role, Set.of(), Set.of(capabilities)));
    }

    private int status(MockMvc mvc, String uri) throws Exception {
        return mvc.perform(get(uri)).andReturn().getResponse().getStatus();
    }

    private static final String[] READS = {"/api/charges", "/api/charges/1", "/api/receivables/students/20/balance",
            "/api/receivables/debtors", "/api/finance/debtors"};

    @Test
    void withTheModelOffEveryStaffLevelRoleKeepsTheDeskAndNobodyElseGetsIt() throws Exception {
        MockMvc off = mvc(false);
        for (Role role : new Role[]{Role.OWNER, Role.ORG_ADMIN, Role.BRANCH_MANAGER, Role.STAFF}) {
            as(role);
            for (String uri : READS) {
                assertThat(status(off, uri)).as("%s %s (model off)", role, uri).isNotEqualTo(403);
            }
        }
        for (Role role : new Role[]{Role.TEACHER, Role.PARENT, Role.STUDENT}) {
            as(role, Capability.VIEW_FINANCE); // a stray capability means nothing while the model is off
            for (String uri : READS) {
                assertThat(status(off, uri)).as("%s %s (model off)", role, uri).isEqualTo(403);
            }
        }
    }

    @Test
    void withTheModelOnStaffSeeFinanceOnlyWithViewFinance() throws Exception {
        MockMvc on = mvc(true);

        as(Role.STAFF, Capability.RECORD_PAYMENT, Capability.MARK_ATTENDANCE, Capability.MANAGE_ENROLLMENTS); // RECEPTION
        for (String uri : READS) {
            assertThat(status(on, uri)).as("reception %s", uri).isEqualTo(403);
        }

        as(Role.STAFF, Capability.VIEW_FINANCE);
        for (String uri : READS) {
            assertThat(status(on, uri)).as("finance desk %s", uri).isNotEqualTo(403);
        }

        as(Role.BRANCH_MANAGER); // a branch manager who was stripped of every capability
        for (String uri : READS) {
            assertThat(status(on, uri)).as("bare branch manager %s", uri).isEqualTo(403);
        }

        as(Role.BRANCH_MANAGER, Capability.VIEW_FINANCE, Capability.RECORD_PAYMENT);
        for (String uri : READS) {
            assertThat(status(on, uri)).as("branch lead %s", uri).isNotEqualTo(403);
        }

        as(Role.ORG_ADMIN); // admins hold every capability implicitly
        for (String uri : READS) {
            assertThat(status(on, uri)).as("admin %s", uri).isNotEqualTo(403);
        }
    }

    @Test
    void theFamilyPathsStayOpenToTheFamilyInBothModes() throws Exception {
        when(domain.recipientsOf(20L)).thenReturn(List.of(11L));
        Receipt receipt = mock(Receipt.class);
        when(receipt.getStudentId()).thenReturn(20L);
        when(receipts.requireReceipt(9L)).thenReturn(receipt);

        for (boolean model : new boolean[]{false, true}) {
            MockMvc mvc = mvc(model);
            CurrentUserContext.set(new CurrentUser(11L, Role.PARENT)); // the guardian on the recipient list
            assertThat(status(mvc, "/api/receivables/students/20/family-balance")).as("guardian family balance, model=%s", model).isEqualTo(200);
            assertThat(status(mvc, "/api/receipts/9")).as("guardian receipt, model=%s", model).isEqualTo(200);

            CurrentUserContext.set(new CurrentUser(12L, Role.PARENT)); // some other family
            assertThat(status(mvc, "/api/receivables/students/20/family-balance")).as("stranger family balance, model=%s", model).isEqualTo(403);
            assertThat(status(mvc, "/api/receipts/9")).as("stranger receipt, model=%s", model).isEqualTo(403);
            assertThat(status(mvc, "/api/receivables/students/20/balance")).as("a parent never sees the full balance, model=%s", model).isEqualTo(403);
        }
    }

    @Test
    void aReceiptIsPrintableByWhoeverRecordsPaymentsAndByFinanceButNotByAStaffAccountWithNeither() throws Exception {
        Receipt receipt = mock(Receipt.class);
        when(receipt.getStudentId()).thenReturn(20L);
        when(receipts.requireReceipt(9L)).thenReturn(receipt);
        MockMvc on = mvc(true);

        as(Role.STAFF, Capability.RECORD_PAYMENT);
        assertThat(status(on, "/api/receipts/9")).as("the receptionist who took the payment").isEqualTo(200);
        as(Role.STAFF, Capability.VIEW_FINANCE);
        assertThat(status(on, "/api/receipts/9")).as("the finance desk").isEqualTo(200);
        as(Role.STAFF, Capability.MARK_ATTENDANCE);
        assertThat(status(on, "/api/receipts/9")).as("staff with neither").isEqualTo(403);
    }
}
