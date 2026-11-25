package com.aulara.organization.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * A price band by centre size (Phase 17). A band is a cap and a price, nothing more — no code branches
 * on a band code, which is what keeps "one plan" from quietly becoming feature tiers.
 *
 * <p>Phase F makes the catalog operator-managed at runtime: caps and prices are edited in place (a price
 * edit never touches an already-drafted invoice, which snapshots its own amount), a band can be retired
 * or marked the trial default, and every change is recorded in {@code plan_band_changes}. Only
 * {@code PlanAdminService} mutates a band, and it records each change as it applies it.
 */
@Entity
@Table(name = "plan_bands")
public class PlanBand {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "plan_id", nullable = false)
    private Long planId;

    @Column(nullable = false, length = 40)
    private String code;

    /** Enforced at enrollment by Phase 18; a change here is re-fanned-out to the entitlement cache. */
    @Column(name = "max_active_students", nullable = false)
    private Integer maxActiveStudents;

    @Column(name = "monthly_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal monthlyPrice;

    @Column(name = "annual_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal annualPrice;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;

    /** V17: the teacher limit next to the student limit (enforced at teacher creation / import / reactivation). */
    @Column(name = "max_active_teachers", nullable = false)
    private Integer maxActiveTeachers;

    /** A retired band keeps serving its existing subscribers but is hidden from the catalog. */
    @Column(nullable = false)
    private boolean active;

    /** The band a newly provisioned trial lands on. Exactly one band is the default. */
    @Column(name = "is_default", nullable = false)
    private boolean defaultBand;

    protected PlanBand() {
        // for JPA
    }

    /** Operator-created band (Phase F): active, and not the default until explicitly made so. */
    public PlanBand(Long planId, String code, Integer maxActiveStudents, BigDecimal monthlyPrice,
                    BigDecimal annualPrice, String currency, Integer sortOrder) {
        // Same backfill rule as V17: a fifth of the student cap, at least 5.
        this(planId, code, maxActiveStudents, Math.max(5, maxActiveStudents / 5), monthlyPrice, annualPrice,
                currency, sortOrder);
    }

    public PlanBand(Long planId, String code, Integer maxActiveStudents, Integer maxActiveTeachers,
                    BigDecimal monthlyPrice, BigDecimal annualPrice, String currency, Integer sortOrder) {
        this.planId = planId;
        this.code = code;
        this.maxActiveStudents = maxActiveStudents;
        this.maxActiveTeachers = maxActiveTeachers;
        this.monthlyPrice = monthlyPrice;
        this.annualPrice = annualPrice;
        this.currency = currency;
        this.sortOrder = sortOrder;
        this.active = true;
        this.defaultBand = false;
    }

    public Long getId() {
        return id;
    }

    public Long getPlanId() {
        return planId;
    }

    public String getCode() {
        return code;
    }

    public Integer getMaxActiveStudents() {
        return maxActiveStudents;
    }

    public Integer getMaxActiveTeachers() {
        return maxActiveTeachers;
    }

    public BigDecimal getMonthlyPrice() {
        return monthlyPrice;
    }

    public BigDecimal getAnnualPrice() {
        return annualPrice;
    }

    public String getCurrency() {
        return currency;
    }

    public Integer getSortOrder() {
        return sortOrder;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isDefault() {
        return defaultBand;
    }

    // ---- Phase F mutation: only PlanAdminService calls these, recording each change it applies ----

    public void changeMaxActiveStudents(Integer value) {
        this.maxActiveStudents = value;
    }

    public void changeMaxActiveTeachers(Integer value) {
        this.maxActiveTeachers = value;
    }

    public void changeMonthlyPrice(BigDecimal value) {
        this.monthlyPrice = value;
    }

    public void changeAnnualPrice(BigDecimal value) {
        this.annualPrice = value;
    }

    public void changeCurrency(String value) {
        this.currency = value;
    }

    public void changeSortOrder(Integer value) {
        this.sortOrder = value;
    }

    public void retire() {
        this.active = false;
    }

    public void setDefault(boolean value) {
        this.defaultBand = value;
    }
}
