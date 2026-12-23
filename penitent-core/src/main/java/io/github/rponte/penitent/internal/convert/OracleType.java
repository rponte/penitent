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

	/**
	 * The type {@code declared} is, by its family; a type no rule checks, as {@code JSON}, is {@link OracleOther}. Kept
	 * per description, which a path asks again for each value it sends: made once, it allocates nothing after.
	 */
	static OracleType of(OracleScalar declared) {
		return OracleTypes.of(declared);
	}

}
