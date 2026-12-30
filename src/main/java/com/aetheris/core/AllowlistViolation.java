package com.aetheris.core;

/** Immutable allowlist finding associated with one reported client mod. */
public record AllowlistViolation(HandshakeCodec.ModEntry entry, AllowlistVerdict verdict) {
}
