package com.settleguard.reconciliation;

public enum RuleVersion {
    V1("v1");

    private final String code;

    RuleVersion(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
