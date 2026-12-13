package io.github.pedropietro.nabuchat.api;

import io.quarkus.runtime.annotations.RegisterForReflection;

/** Error body of the REST API. Returned from exception mappers, so registered for the native image. */
@RegisterForReflection
public record ApiError(String message) {
}
