package io.github.rponte.penitent.internal.convert;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * How {@link OracleType#of} chooses a description's class, and keeps it (#567). A description is a value, and a path
 * asks again for each value it sends, from its slot or its attribute: kept, its type allocates nothing after the
 * first. A bridge until decision 0002's step 3 keeps each value's type where the value is, its slot or its node, and
 * the hot path asks this no more (#568).
 */
final class OracleTypes {

	/** At most this many descriptions, an application's routines' and types'; past it, a type is made for each ask. */
	private static final int KEPT = 4096;

	private static final ConcurrentMap<OracleScalar, OracleType> RESOLVED = new ConcurrentHashMap<>();

	private OracleTypes() {
	}

	/** The type of {@code declared}: the one kept, or resolved now, and kept while there is room. */
	static OracleType of(OracleScalar declared) {
		OracleType known = RESOLVED.get(declared);
		if (known != null) {
			return known;
		}
		OracleType type = resolve(declared);
		if (RESOLVED.size() < KEPT) {
			RESOLVED.putIfAbsent(declared, type);
		}
		return type;
	}

	/** The type {@code declared} is, by its family, made anew. */
	static OracleType resolve(OracleScalar declared) {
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
		if (declared.isJson()) {
			return new OracleJson(declared);
		}
		return new OracleOther(declared);
	}
}
