package com.example.woshield.core;

/**
 * Unified async result contract shared across repositories and services.
 */
public interface ResultCallback<T> {
    void onSuccess(T result);

    void onError(String errorMessage);
}
