package com.yourowncrm.dto.request;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.yourowncrm.model.enums.PaymentMethod;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public class PaymentRequest {
    @NotNull private Long customerId;
    private List<Long> invoiceIds; // optional — empty = outstanding payment
    private Long appointmentId;    // optional — links payment directly to appointment
    private Map<Long, BigDecimal> allocation;
    @NotNull private PaymentMethod method;
    @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) private BigDecimal amount;
    @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) private BigDecimal tipAmount = BigDecimal.ZERO;
    private LocalDate paymentDate;
    private Long discountCodeId;
    private String discountCode;
    private String discountType;
    private BigDecimal discountValue;
    private String reference;
    private String notes;
    @JsonIgnore private boolean stripeVerified = false;
    public PaymentRequest() {}
    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long v) { this.customerId=v; }
    public List<Long> getInvoiceIds() { return invoiceIds; }
    public void setInvoiceIds(List<Long> v) { this.invoiceIds=v; }
    public Long getAppointmentId() { return appointmentId; }
    public void setAppointmentId(Long v) { this.appointmentId=v; }
    public Map<Long, BigDecimal> getAllocation() { return allocation; }
    public void setAllocation(Map<Long, BigDecimal> v) { this.allocation=v; }
    public PaymentMethod getMethod() { return method; }
    public void setMethod(PaymentMethod v) { this.method=v; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal v) { this.amount=v; }
    public BigDecimal getTipAmount() { return tipAmount; }
    public void setTipAmount(BigDecimal v) { this.tipAmount=v; }
    public LocalDate getPaymentDate() { return paymentDate; }
    public void setPaymentDate(LocalDate v) { this.paymentDate=v; }
    public Long getDiscountCodeId() { return discountCodeId; }
    public void setDiscountCodeId(Long v) { this.discountCodeId=v; }
    public String getDiscountCode() { return discountCode; }
    public void setDiscountCode(String v) { this.discountCode=v; }
    public String getDiscountType() { return discountType; }
    public void setDiscountType(String v) { this.discountType=v; }
    public BigDecimal getDiscountValue() { return discountValue; }
    public void setDiscountValue(BigDecimal v) { this.discountValue=v; }
    public String getReference() { return reference; }
    public void setReference(String v) { this.reference=v; }
    public String getNotes() { return notes; }
    public void setNotes(String v) { this.notes=v; }
    @JsonIgnore public boolean isStripeVerified() { return stripeVerified; }
    @JsonIgnore public void markStripeVerified() { this.stripeVerified = true; }
}
