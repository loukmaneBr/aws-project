package com.aulara.organization.service;

import com.aulara.common.observability.JobRunRecorder;
import com.aulara.organization.domain.entity.Invoice;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.domain.enums.SaasSubscriptionStatus;
import com.aulara.organization.repository.InvoiceRepository;
import com.aulara.organization.repository.SaasSubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;

/**
 * Nightly renewal invoicing (Phase G): as an ACTIVE subscription's term nears its end, draft and issue
 * the invoice for the <em>next</em> term, so no renewal depends on an operator remembering a date.
 * Aulara still charges nothing — the invoice is a record the operator marks paid when money arrives,
 * and paying it rolls the term forward ({@link SaasSubscriptionService#markSettled}).
 *
 * <p>Idempotent: a term that already has an invoice is never drafted twice, so a second run the same
 * night — or a run after an earlier partial failure — adds nothing. Each tenant is processed in its own
 * transaction, mirroring {@link TrialExpiryJob}: one failure never stops the sweep for the rest.
 */
@Component
public class RenewalInvoiceJob {

    private static final Logger log = LoggerFactory.getLogger(RenewalInvoiceJob.class);

    private final SaasSubscriptionRepository subscriptions;
    private final InvoiceRepository invoices;
    private final InvoiceService invoiceService;
    private final JobRunRecorder jobRuns;
    private final TransactionTemplate transactionTemplate;
    private final int leadDays;

    public RenewalInvoiceJob(SaasSubscriptionRepository subscriptions, InvoiceRepository invoices,
                             InvoiceService invoiceService, JobRunRecorder jobRuns,
                             PlatformTransactionManager transactionManager,
                             @Value("${aulara.commercial.renewal-lead-days:14}") int leadDays) {
        this.subscriptions = subscriptions;
        this.invoices = invoices;
        this.invoiceService = invoiceService;
        this.jobRuns = jobRuns;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.leadDays = leadDays;
    }

    @Scheduled(cron = "${aulara.commercial.renewal-cron:0 30 2 * * *}")
    @SchedulerLock(name = "organization.renewal-invoice", lockAtLeastFor = "PT5M")
    public void sweep() {
        jobRuns.record("renewal-invoicing", JobRunRecorder.SCOPE_ALL, () -> run(LocalDate.now()));
    }

    /** Visible for testing so a sweep can run against a pinned date. Returns invoices drafted+issued. */
    public int run(LocalDate today) {
        LocalDate horizon = today.plusDays(leadDays);
        List<SaasSubscription> due =
                subscriptions.findByStatusAndPeriodEndLessThanEqual(SaasSubscriptionStatus.ACTIVE, horizon);
        int drafted = 0;
        for (SaasSubscription subscription : due) {
            try {
                Boolean created = transactionTemplate.execute(tx -> {
                    SaasSubscription managed = subscriptions.findById(subscription.getId()).orElseThrow();
                    return draftRenewalIfMissing(managed);
                });
                if (Boolean.TRUE.equals(created)) {
                    drafted++;
                }
            } catch (RuntimeException ex) {
                // One tenant's failure must not stop the sweep for the rest.
                log.error("renewal invoicing failed for org {}: {}",
                        subscription.getOrganizationId(), ex.toString(), ex);
            }
        }
        if (drafted > 0) {
            log.info("renewal invoicing: {} invoice(s) drafted+issued as of {}", drafted, today);
        }
        return drafted;
    }

    private boolean draftRenewalIfMissing(SaasSubscription subscription) {
        if (subscription.getPeriodEnd() == null) {
            return false; // no settled term yet — nothing to renew
        }
        LocalDate nextStart = subscription.getPeriodEnd().plusDays(1);
        LocalDate nextEnd = subscription.getBillingInterval().periodEndFrom(nextStart);
        if (invoices.existsByOrganizationIdAndPeriodStartAndPeriodEnd(
                subscription.getOrganizationId(), nextStart, nextEnd)) {
            return false; // the renewal for this term already exists — idempotent
        }
        Invoice invoice = invoiceService.draft(subscription.getOrganizationId(), nextStart, nextEnd, "Auto renewal");
        invoiceService.issue(invoice.getId());
        log.info("renewal invoice {} issued for org {} term {}..{}",
                invoice.getId(), subscription.getOrganizationId(), nextStart, nextEnd);
        return true;
    }
}
