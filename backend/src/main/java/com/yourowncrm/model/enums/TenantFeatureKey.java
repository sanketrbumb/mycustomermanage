package com.yourowncrm.model.enums;

public enum TenantFeatureKey {
    ADD_TIPS(
        "Add Tips in Payment",
        "Allow collecting tips during payment and adding a separate Tips line item to invoices."
    ),
    ENABLE_MEMBERSHIP(
        "Enable Membership",
        "Show the Membership & Referral section in Customer profiles."
    ),
    ENABLE_INSURANCES(
        "Enable Insurances",
        "Enable the Insurances Master List in Library and subscriber insurance tracking in Customer profiles."
    );

    private final String label;
    private final String description;

    TenantFeatureKey(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String getLabel() {
        return label;
    }

    public String getDescription() {
        return description;
    }
}

