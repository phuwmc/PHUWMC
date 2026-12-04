package com.phuwmc.core.core;

/** Outcome of loading or reloading a configuration file or module. */
public enum ReloadResult {
    SUCCESS,
    WARNINGS,
    FAILED;

    /** The worse of two results. */
    public ReloadResult and(ReloadResult other) {
        return other.ordinal() > ordinal() ? other : this;
    }
}
