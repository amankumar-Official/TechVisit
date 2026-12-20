package com.techvisit.enums;

public enum PaymentMethod {
    UPI("UPI"),
    CARD("Debit / Credit Card"),
    NET_BANKING("Net Banking"),
    CASH("Cash to Technician");

    private final String label;

    PaymentMethod(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
