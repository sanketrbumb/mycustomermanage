package com.yourowncrm.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenancy_customer_profiles")
public class TenancyCustomerProfile {

    @Id
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "details_ciphertext", columnDefinition = "BYTEA")
    private byte[] detailsCiphertext;

    @Column(name = "kms_key_name", length = 512)
    private String kmsKeyName;

    @Column(name = "updated_by_admin_id")
    private Long updatedByAdminId;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    public UUID getTenantId() { return tenantId; }
    public void setTenantId(UUID v) { this.tenantId = v; }
    public byte[] getDetailsCiphertext() { return detailsCiphertext; }
    public void setDetailsCiphertext(byte[] v) { this.detailsCiphertext = v; }
    public String getKmsKeyName() { return kmsKeyName; }
    public void setKmsKeyName(String v) { this.kmsKeyName = v; }
    public Long getUpdatedByAdminId() { return updatedByAdminId; }
    public void setUpdatedByAdminId(Long v) { this.updatedByAdminId = v; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
