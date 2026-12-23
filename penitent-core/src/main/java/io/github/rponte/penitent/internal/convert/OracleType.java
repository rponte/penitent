package io.github.rponte.penitent.internal.convert;

/**
 * An Oracle type's behavior, a class per family of scalar type, each owning the rules of its type (decision 0002,
 * #567). {@link OracleScalar} stays what it is, the description the dictionary or a cursor's metadata gives; a type is
 * resolved from it by {@link #of}, and holds it. Step 1 of the decision: what a type takes and refuses of a Java type,
 * with the refusals' texts as they were. The typed database value, its checks and its paths come with the next steps.
 */
public sealed interface OracleType permits OracleNumber, OracleBinaryFloat, OracleText, OracleClob, OracleRowid,
		OracleDate, OracleTimestamp, OracleTimestampTz, OracleIntervalDs, OracleIntervalYm, OracleRaw, OracleBlob,
		OracleBoolean, OracleOther {

	/** Which way a value goes, for what a type takes of it. */
	enum Direction {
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

	/** The description it was resolved from. */
	OracleScalar declared();

	/** As a message names it: "NUMBER(10,0)", "INTERVAL DAY(2) TO SECOND(6)". */
	default String shown() {
		return declared().shown();
	}

	/**
	 * Why this type refuses {@code javaType} going {@code direction}, whatever the value, as the text that follows
	 * "is" in a message; or {@code null} when it takes it.
	 */
	String refusal(Class<?> javaType, Direction direction);

	/**
	 * Why {@code javaType} would lose or invent a time zone with this type, without an error, or {@code null}: a date
	 * or a time with a time zone, or without one, which every path checks, both ways.
	 */
	default String timeZoneRefusal(Class<?> javaType) {
		return null;
	}

	/** The type {@code declared} is, by its family; a type no rule checks, as {@code JSON}, is {@link OracleOther}. */
	static OracleType of(OracleScalar declared) {
		if (declared.isBoolean()) {
			return new OracleBoolean(declared);
		}
		if (declared.isBinaryFloatingPoint()) {
			return new OracleBinaryFloat(declared);
		}
		if (declared.isNumber()) {
			return new OracleNumber(declared);
		}
		if (declared.isClob()) {
			return new OracleClob(declared);
		}
		if (declared.isText()) {
			return new OracleText(declared);
		}
		if (declared.isRowid()) {
			return new OracleRowid(declared);
		}
		if (declared.isDateTime()) {
			String type = declared.type().toUpperCase(java.util.Locale.ROOT);
			return type.contains(" WITH ") ? new OracleTimestampTz(declared)
					: type.startsWith("TIMESTAMP") ? new OracleTimestamp(declared) : new OracleDate(declared);
		}
		if (declared.isDayToSecond()) {
			return new OracleIntervalDs(declared);
		}
		if (declared.isYearToMonth()) {
			return new OracleIntervalYm(declared);
		}
		if (declared.isRaw()) {
			return new OracleRaw(declared);
		}
		if (declared.isBlob()) {
			return new OracleBlob(declared);
		}
		return new OracleOther(declared);
	}
}
