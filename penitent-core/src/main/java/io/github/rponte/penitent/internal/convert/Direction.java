package io.github.rponte.penitent.internal.convert;

/** Which way a value goes, for what an {@link OracleType} takes of it (#567). */
public enum Direction {
	/** Sent: an {@code IN}, and an {@code IN OUT}'s value as a parameter checks it. */
	SENT,
	/** Only read: an {@code OUT}, a return value, a cursor's column. */
	READ,
	/**
	 * An attribute's or a field's, whose binding writes and reads it: refused only where both ways refuse, a value
	 * sent being checked again as it is (#507, #565).
	 */
	BOTH_WAYS
}
