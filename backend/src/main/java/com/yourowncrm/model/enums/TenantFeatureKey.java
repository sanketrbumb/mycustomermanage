package com.yourowncrm.model.enums;

public enum TenantFeatureKey {
    ADD_TIPS(
        "Add Tips in Payment",
        "Allow collecting tips during payment and adding a separate Tips line item to invoices."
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

