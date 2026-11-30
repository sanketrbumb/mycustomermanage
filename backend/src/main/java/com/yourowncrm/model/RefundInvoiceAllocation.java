package com.yourowncrm.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "refund_invoice_allocations")
public class RefundInvoiceAllocation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "refund_id", nullable = false)
    private Refund refund;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invoice_id", nullable = false)
    private Invoice invoice;

    @Column(name = "amount_reversed", precision = 10, scale = 2, nullable = false)
    private BigDecimal amountReversed;

    protected RefundInvoiceAllocation() { }

    public RefundInvoiceAllocation(UUID tenantId, Refund refund, Invoice invoice, BigDecimal amountReversed) {
        this.tenantId = tenantId;
        this.refund = refund;
        this.invoice = invoice;
        this.amountReversed = amountReversed;
    }

    public Long getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public Refund getRefund() { return refund; }
    public Invoice getInvoice() { return invoice; }
    public BigDecimal getAmountReversed() { return amountReversed; }
}
