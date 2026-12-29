package com.yourowncrm.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "appointment_notes")
public class AppointmentNotes {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "appointment_id", nullable = false)
    private Long appointmentId;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(columnDefinition = "TEXT") private String subjective;
    @Column(columnDefinition = "TEXT") private String history;
    @Column(name = "reason_for_visit", columnDefinition = "TEXT") private String reasonForVisit;
    @Column(columnDefinition = "TEXT") private String objective;
    @Column(name = "allergies_reaction", columnDefinition = "TEXT") private String allergiesReaction;
    @Column(columnDefinition = "TEXT") private String assessment;
    @Column(columnDefinition = "TEXT") private String plan;
    @Column(name = "additional_notes", columnDefinition = "TEXT") private String additionalNotes;
    @Column(name = "chief_complaint", length = 300) private String chiefComplaint;
    @Column(columnDefinition = "TEXT") private String followup;
    @Column(columnDefinition = "TEXT") private String treatment;
    @Column(name = "products_used", columnDefinition = "TEXT") private String products;
    @Column(name = "therapist_initials", length = 10) private String therapistInitials;

    @Column(name = "note_type", nullable = false, length = 64)
    private String noteType = "SOAP";

    @Column(name = "height_in", precision = 6, scale = 2) private BigDecimal heightIn;
    @Column(name = "weight_lb", precision = 6, scale = 2) private BigDecimal weightLb;
    @Column(name = "temperature_f", precision = 5, scale = 2) private BigDecimal temperatureF;
    @Column(name = "blood_pressure", length = 32) private String bloodPressure;
    @Column(name = "so2", length = 16) private String so2;
    @Column(name = "bmi", precision = 6, scale = 2) private BigDecimal bmi;

    @Column(name = "created_by") private Long createdBy;
    @Column(name = "updated_by") private Long updatedBy;
    @Column(name = "created_at", insertable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", insertable = false, updatable = false) private Instant updatedAt;

    public AppointmentNotes() {}
    public Long getId() { return id; }
    public Long getAppointmentId() { return appointmentId; }
    public void setAppointmentId(Long v) { this.appointmentId = v; }
    public UUID getTenantId() { return tenantId; }
    public void setTenantId(UUID v) { this.tenantId = v; }
    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long v) { this.customerId = v; }
    public String getSubjective() { return subjective; }
    public void setSubjective(String v) { this.subjective = v; }
    public String getHistory() { return history; }
    public void setHistory(String v) { this.history = v; }
    public String getReasonForVisit() { return reasonForVisit; }
    public void setReasonForVisit(String v) { this.reasonForVisit = v; }
    public String getObjective() { return objective; }
    public void setObjective(String v) { this.objective = v; }
    public String getAllergiesReaction() { return allergiesReaction; }
    public void setAllergiesReaction(String v) { this.allergiesReaction = v; }
    public String getAssessment() { return assessment; }
    public void setAssessment(String v) { this.assessment = v; }
    public String getPlan() { return plan; }
    public void setPlan(String v) { this.plan = v; }
    public String getAdditionalNotes() { return additionalNotes; }
    public void setAdditionalNotes(String v) { this.additionalNotes = v; }
    public String getChiefComplaint() { return chiefComplaint; }
    public void setChiefComplaint(String v) { this.chiefComplaint = v; }
    public String getFollowup() { return followup; }
    public void setFollowup(String v) { this.followup = v; }
    public String getTreatment() { return treatment; }
    public void setTreatment(String v) { this.treatment = v; }
    public String getProducts() { return products; }
    public void setProducts(String v) { this.products = v; }
    public String getTherapistInitials() { return therapistInitials; }
    public void setTherapistInitials(String v) { this.therapistInitials = v; }
    public String getNoteType() { return noteType; }
    public void setNoteType(String v) { this.noteType = v; }
    public BigDecimal getHeightIn() { return heightIn; }
    public void setHeightIn(BigDecimal v) { this.heightIn = v; }
    public BigDecimal getWeightLb() { return weightLb; }
    public void setWeightLb(BigDecimal v) { this.weightLb = v; }
    public BigDecimal getTemperatureF() { return temperatureF; }
    public void setTemperatureF(BigDecimal v) { this.temperatureF = v; }
    public String getBloodPressure() { return bloodPressure; }
    public void setBloodPressure(String v) { this.bloodPressure = v; }
    public String getSo2() { return so2; }
    public void setSo2(String v) { this.so2 = v; }
    public BigDecimal getBmi() { return bmi; }
    public void setBmi(BigDecimal v) { this.bmi = v; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long v) { this.createdBy = v; }
    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long v) { this.updatedBy = v; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
