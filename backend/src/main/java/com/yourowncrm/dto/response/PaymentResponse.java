package com.yourowncrm.dto.response;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public class PaymentResponse {
    public Long id;
    public String paymentNumber;
    public Long customerId;
    public String customerFullName;
    public BigDecimal amount;
    public BigDecimal tipAmount;
    public BigDecimal chargeAmount;
    public BigDecimal discountAmount;
    public String discountCode;
    public String method;
    public String reference;
    public LocalDate paymentDate;
    public String notes;
    public List<String> invoiceNumbers;
    public Long appointmentId;
    public String locationName;
    public String locationAddress;
    public String resourceName;
    public String postedBy;
}
