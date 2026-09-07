package com.yourowncrm.model;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "external_providers", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"tenant_id", "provider_type"})
})
public class ExternalProvider extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "provider_type", nullable = false, length = 20)
    private String providerType; // 'EMAIL' or 'SMS'

    @Column(name = "provider_name", nullable = false, length = 50)
    private String providerName; // e.g. 'SMTP', 'SendGrid', 'Twilio'

    @Column(name = "config_json", columnDefinition = "TEXT")
    private String configJson;

    @Column(nullable = false)
    private boolean active = true;

    public ExternalProvider() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public UUID getTenantId() { return tenantId; }
    public void setTenantId(UUID tenantId) { this.tenantId = tenantId; }

    public String getProviderType() { return providerType; }
    public void setProviderType(String providerType) { this.providerType = providerType; }

    public String getProviderName() { return providerName; }
    public void setProviderName(String providerName) { this.providerName = providerName; }

    public String getConfigJson() { return configJson; }
    public void setConfigJson(String configJson) { this.configJson = configJson; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
