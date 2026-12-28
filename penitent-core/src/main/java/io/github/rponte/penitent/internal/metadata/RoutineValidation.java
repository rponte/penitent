package io.github.rponte.penitent.internal.metadata;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.time.temporal.Temporal;
import java.util.Collection;
import java.util.List;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.CollectionType;
import io.github.rponte.penitent.internal.convert.CompositeType;
import io.github.rponte.penitent.internal.convert.Direction;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.BooleanStrategy;
import io.github.rponte.penitent.internal.convert.ConverterLookup;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.TextConversions;
import io.github.rponte.penitent.internal.convert.JsonCodec;
import io.github.rponte.penitent.internal.convert.BinaryFloatingPoint;
import io.github.rponte.penitent.internal.convert.OracleNumberLimits;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * Whether a method and the routine it maps agree, checked before the call: afterwards, the routine
 * would already have done its work, and the user would get an {@code ORA-} error about text they did
 * not write. Some checks run once, when the routine is described, because they need the dictionary;
 * the others run on every call.
 */
public final class RoutineValidation {

	private final RoutineMetadata routine;

	public RoutineValidation(RoutineMetadata routine) {
		this.routine = routine;
	}

	/** How a refusal names a parameter: {@code P_X of SCHEMA.PACKAGE.ROUTINE}, or the return value. */
	private String nameOf(Argument argument) {
		return (argument.isReturnValue() ? "the return value" : argument.name()) + " of " + routine.qualifiedName();
	}

	/**
	 * Checks the arity. The message names the parameters the database expects, because that is the
	 * information the user does not have at hand when getting it wrong.
	 */
	public void requireArity(int javaArgumentCount) {
		List<Argument> params = routine.parameters();
		int required = routine.requiredParameterCount();

		if (javaArgumentCount < required || javaArgumentCount > params.size()) {
			String expected = required == params.size()
					? String.valueOf(params.size())
					: required + " to " + params.size() + " (the last ones have DEFAULT)";
			throw new PlsqlMappingException("the method declares " + javaArgumentCount
					+ (javaArgumentCount == 1 ? " parameter" : " parameters") + ", but " + routine.qualifiedName()
					+ " expects " + expected + ": " + params);
		}
	}

	/** A function mapped to a {@code void} method would have its return value silently discarded. */
	public void requireProcedure() {
		routine.returnValue().ifPresent(ret -> {
			throw new PlsqlMappingException("the method is void, but " + routine.qualifiedName()
					+ " is a function that returns " + ret.dataType() + "; declare the return type in the method");
		});
	}

	/** The reverse: a method with a return value pointing at a procedure would have nothing to return. */
	public void requireFunction() {
		if (routine.returnValue().isEmpty()) {
			throw new PlsqlMappingException("the method declares a return value, but " + routine.qualifiedName()
					+ " is a procedure and returns nothing; use void");
		}
	}

	/** Before calling: afterwards, the routine would already have done its work, and the value would be lost. */
	public void requireTemporalTypesToAgree(Method method, PlsqlConverters converters) {
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = routine.parameters();

		for (int i = 0; i < javaParameters.length; i++) {
			Class<?> sent = RoutineMetadata.sentTypeOf(method, javaParameters[i], converters);
			// the argument's, resolved as it was described, as this runs on every call (#598)
			OracleType type = params.get(i).declaredType();
			OracleScalar target = type.declared();
			requireTemporalTypeToAgree(params.get(i), type, sent);
			requireLiteralsToAgree(params.get(i), javaParameters[i].getAnnotation(PlsqlBoolean.class));
			if (!params.get(i).isStruct() && !params.get(i).isCollection()) {
				// a pair with no single conversion, refused before any value (#199): an OUT only reads it
				// a type Penitent does not carry, whatever the direction (#206)
				String unknown = TextConversions.unknownRefusal(target, sent, ConverterLookup.javaTypes(converters));
				if (unknown != null) {
					throw new PlsqlMappingException(nameOf(params.get(i)) + " is " + unknown);
				}
				String refusal = params.get(i).isIn() ? type.refusal(sent, Direction.SENT)
						: type.refusal(sent, Direction.READ);
				if (refusal != null) {
					throw new PlsqlMappingException(nameOf(params.get(i)) + " is " + refusal);
				}
			}
		}
		if (ReturnType.of(method) != void.class) {
			AppliedConverter applied = RoutineMetadata.converterOfReturn(method, converters);
			Class<?> received = applied == null || applied.elementWise() ? ReturnType.of(method)
					: applied.databaseType();
			routine.returnValue().ifPresent(value -> {
				OracleType type = value.declaredType();
				OracleScalar target = type.declared();
				requireTemporalTypeToAgree(value, type, received);
				requireLiteralsToAgree(value, method.getAnnotation(PlsqlBoolean.class));
				// a type Penitent does not carry (#206); a text read into a date or a time (#199): before any value
				String unknown = value.isStruct() || value.isCollection() ? null
						: TextConversions.unknownRefusal(target, received, ConverterLookup.javaTypes(converters));
				if (unknown != null) {
					throw new PlsqlMappingException(nameOf(value) + " is " + unknown);
				}
				String refusal = value.isStruct() || value.isCollection() ? null
						: type.refusal(received, Direction.READ);
				if (refusal != null) {
					throw new PlsqlMappingException(nameOf(value) + " is " + refusal);
				}
			});
		}
	}

	/**
	 * A literal of {@code @PlsqlBoolean} with blanks it cannot have, on any type (#554), or that is not a number, for a
	 * number (#197): before any value.
	 */
	private void requireLiteralsToAgree(Argument argument, PlsqlBoolean literals) {
		String blanks = BooleanStrategy.blanksRefusal(literals);
		if (blanks != null) {
			throw new PlsqlMappingException(nameOf(argument) + ": " + blanks);
		}
		String refusal = argument.isNumeric() ? BooleanStrategy.numericLiteralRefusal(literals) : null;
		if (refusal != null) {
			throw new PlsqlMappingException(nameOf(argument) + " is " + argument.dataType() + ", and " + refusal);
		}		if (literals != null && OracleNumberLimits.isBinaryFloatingPoint(argument.dataType())) {
			// a literal the type does not hold, which a value sent would be rounded from, and a value read never match,
			// as an element's and an attribute's are refused (#555)
			for (String literal : new String[] { literals.trueValue(), literals.falseValue() }) {
				if (!literal.isEmpty()) {
					try {
						BinaryFloatingPoint.encoded(literal, argument.dataType());
					} catch (ScalarCodec.ConversionException e) {
						throw new PlsqlMappingException(nameOf(argument) + ": " + e.getMessage(), e);
					}
				}
			}
		}
	}

	private void requireTemporalTypeToAgree(Argument argument, OracleType target, Class<?> javaType) {
		String refusal = target.timeZoneRefusal(javaType);
		if (refusal != null) {
			throw new PlsqlMappingException(nameOf(argument) + " is " + argument.dataType() + ", and " + refusal);
		}
	}

	/**
	 * Whatever is {@code OUT} in the database is {@link PlsqlOut} in Java, and vice versa. Checking
	 * on the way in avoids an {@code ORA-06550} pointing at text the user did not write.
	 */
	public void requireOutParametersToAgree(Method method) {
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = routine.parameters();

		for (int i = 0; i < javaParameters.length; i++) {
			Argument param = params.get(i);
			boolean holder = OutParameters.isDeclaredBy(javaParameters[i]);
			if (param.isOut() && !holder) {
				throw new PlsqlMappingException(nameOf(param) + " is " + param.inOut()
						+ "; declare PlsqlOut<T> in this position, not "
						+ javaParameters[i].getType().getSimpleName());
			}
			if (!param.isOut() && holder) {
				throw new PlsqlMappingException(nameOf(param) + " is IN; declare the value in this position, not PlsqlOut");
			}
			if (holder && OutParameters.valueClassOf(javaParameters[i]) == null) {
				throw new PlsqlMappingException(nameOf(param) + " is a PlsqlOut without a type; declare PlsqlOut<SomeType>");
			}
		}
	}

	/**
	 * The driver does not write an {@code INDEX BY VARCHAR2}, and when reading one it loses the keys,
	 * which are its whole reason to exist.
	 */
	public static void requireNotIndexedByText(String indexBy, String container, String typeName) {
		if (indexBy != null && indexBy.contains("CHAR")) {
			throw new PlsqlMappingException(container + "." + typeName + " is INDEX BY " + indexBy
					+ ", and JDBC does not carry the keys. Expose a routine with a TABLE OF collection"
					+ " or a cursor, or call the routine via @PlsqlBlock with scalars");
		}
	}

	/**
	 * Why {@code element} cannot be read from an {@code INDEX BY} of {@code elementType}, as the dictionary spells it,
	 * or {@code null}. The driver does not give its own types for an {@code INDEX BY}'s elements, which some are read
	 * from: a {@code ZonedDateTime} would read a null element, without an error, its region lost; and of a
	 * {@code DATE} or a {@code TIMESTAMP}, a {@code LocalDateTime} and a {@code LocalDate} too, and a {@code String} and
	 * a {@code java.sql.Date} would be read through the JVM's time zone, which shifts a wall time it skipped (#639).
	 * Measured on 12.2 and 26ai, with drivers 19, 21 and 23.
	 */
	public static String indexByRefusal(Class<?> element, String elementType) {
		if (element == java.time.ZonedDateTime.class) {
			return "in an INDEX BY, the driver does not return the region of a ZonedDateTime; declare OffsetDateTime or"
					+ " Instant";
		}
		if (elementType != null && isWallTime(elementType) && (element == java.time.LocalDateTime.class
				|| element == java.time.LocalDate.class || element == String.class || element == java.sql.Date.class)) {
			return "in an INDEX BY of DATE or TIMESTAMP, the driver gives a LocalDateTime or a LocalDate as null, and a"
					+ " String or a java.sql.Date only through the JVM's time zone, which shifts a wall time that zone"
					+ " skipped, so " + element.getSimpleName() + " is not read: declare java.sql.Timestamp, a type of"
					+ " the JVM's time zone, or have the routine hand back a TABLE OF";
		}
		return null;
	}

	/** A {@code DATE} or a {@code TIMESTAMP} without a time zone, as the dictionary spells it. */
	private static boolean isWallTime(String type) {
		return OracleScalar.of(type).isDateTime() && !type.contains("TIME ZONE") && !type.endsWith(" TZ");
	}

	/**
	 * When writing, the driver numbers an {@code INDEX BY} from 0, not from 1 like a {@code TABLE
	 * OF}: a {@code FOR i IN 1..p.COUNT} in the routine would read the wrong element, or not even
	 * find the last one. That is why it is only supported for reading.
	 */
	/**
	 * A JSON value declared as a type the library reads and writes ({@link JsonCodec#accepts}), and a {@code Map} or a
	 * {@code List} with type arguments that describe a document: {@code Map<String, Object>} and {@code List<Object>}.
	 * A parameter's type already picks the routine's version; the return value's is checked here. A converter's
	 * database type is the converter's to fit, as for any other type. It reads nothing from the dictionary.
	 */
	public void requireJsonTypesToFit(Method method, PlsqlConverters converters) {
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = routine.parameters();
		for (int i = 0; i < javaParameters.length && i < params.size(); i++) {
			Argument param = params.get(i);
			if (param.isJson() && RoutineMetadata.converterOf(method, javaParameters[i], converters) == null) {
				requireJsonType(param, OutParameters.isDeclaredBy(javaParameters[i])
						? OutParameters.valueTypeOf(javaParameters[i])
						: javaParameters[i].getParameterizedType());
			}
		}
		java.util.Optional<Argument> returned = routine.returnValue().filter(Argument::isJson);
		if (returned.isPresent() && RoutineMetadata.converterOfReturn(method, converters) == null) {
			requireJsonType(returned.get(), ReturnType.genericOf(method));
		}
	}

	private void requireJsonType(Argument argument, java.lang.reflect.Type declared) {
		Class<?> raw = declared instanceof java.lang.reflect.ParameterizedType parameterized
				? (Class<?>) parameterized.getRawType()
				: declared instanceof Class<?> type ? type : Object.class;
		if (raw != Object.class && !JsonCodec.accepts(raw)) {
			throw new PlsqlMappingException(nameOf(argument) + " is Oracle's JSON type, which maps to String for its"
					+ " text, Map<String, Object> for an object, List<Object> for an array, or a number or a Boolean for"
					+ " a scalar, not " + declared.getTypeName());
		}
		String problem = JsonCodec.typeArgumentProblem(declared);
		if (problem != null) {
			throw new PlsqlMappingException(nameOf(argument) + " is Oracle's JSON type, " + problem);
		}
	}

	private List<Argument> boundArguments(Method method) {
		List<Argument> arguments = new java.util.ArrayList<>(
				routine.parameters().subList(0, Math.min(method.getParameterCount(), routine.parameters().size())));
		routine.returnValue().ifPresent(arguments::add);
		return arguments;
	}

	/**
	 * A call that failed with {@code ORA-17074} or {@code ORA-17060}, the driver's errors for a type it cannot
	 * describe, because of JSON: a collection of JSON, which a package may declare though a schema cannot, a RECORD
	 * with a JSON field, or a {@code %ROWTYPE} of a table with a JSON column. It is looked into only once a call has
	 * failed, so that a call that works reads nothing more from the dictionary; with no JSON found, the original error
	 * goes on.
	 */
	public void explainUndescribableJson(Method method, TypeDescriptions types, Dictionary dictionary, java.sql.SQLException cause) {
		for (Argument argument : boundArguments(method)) {
			if (argument.isCollection() && "JSON".equals(
					RoutineMetadata.collectionTypeOf(types, dictionary, argument, routine.schema()).scalarElement())) {
				throw new PlsqlMappingException(nameOf(argument) + " is " + JSON_COLLECTION, cause);
			}
			if (argument.isStruct()) {
				CompositeType type = argument.compositeType(routine.schema());
				List<String> json = jsonAttributesOf(types, dictionary, type);
				if (!json.isEmpty()) {
					throw new PlsqlMappingException(nameOf(argument) + ": " + jsonRefusal(type, json), cause);
				}
			}
		}
	}

	/** Why a collection of JSON is refused, after "is". */
	public static final String JSON_COLLECTION = "a collection of JSON, which the Oracle driver cannot describe"
			+ " (ORA-17074): pass the documents one at a time, or as one JSON array";

	/** The JSON fields of a RECORD, or the JSON columns behind a {@code %ROWTYPE}; an OBJECT cannot have any. */
	private static List<String> jsonAttributesOf(TypeDescriptions types, Dictionary dictionary, CompositeType type) {
		return types.composite(type, dictionary).jsonAttributes();
	}

	/**
	 * Why a RECORD with a JSON field, or a {@code %ROWTYPE} of a table with a JSON column, which Oracle allows from 21c
	 * on, is refused: the driver cannot describe either, and fails with {@code ORA-17060}.
	 */
	public static String jsonRefusal(CompositeType type, List<String> json) {
		boolean row = type.kind() == CompositeType.Kind.ROWTYPE;
		return type.bindName() + " has " + (row ? "a JSON column " : "a JSON field ") + json
				+ ", which the Oracle driver cannot describe (ORA-17060): "
				+ (row ? "read the rows through a cursor, where a JSON column is supported"
						: "declare the field as VARCHAR2 or CLOB, or pass the document as a parameter of its own");
	}

	/**
	 * {@code Object} declared for a parameter or the return value, refused by the declaration, before anything else
	 * looks at its type (#441): it says nothing of the value, and left the Java type to the driver, which gave a
	 * {@code java.sql.Date} for a {@code DATE}, its time hidden, a {@code BigDecimal} for a {@code BOOLEAN} on some
	 * versions and a driver's proxy for a LOB, and let a value with a time zone into a {@code DATE}. A type variable is
	 * {@code Object} once compiled, a method's own or an interface's, which Penitent does not resolve. A converter is
	 * never one of {@code Object}: {@link io.github.rponte.penitent.convert.PlsqlConverters} refuses it, and a
	 * {@code @PlsqlConvert} of one is refused first, as its own refusal says more.
	 */
	public void requireNoObject(Method method, PlsqlConverters converters) {
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = routine.parameters();
		for (int i = 0; i < javaParameters.length && i < params.size(); i++) {
			boolean holder = OutParameters.isDeclaredBy(javaParameters[i]);
			if (holder != params.get(i).isOut()) {
				continue; // an OUT without PlsqlOut, or the reverse, has its own refusal, on the call
			}
			java.lang.reflect.Type declared = holder ? OutParameters.valueTypeOf(javaParameters[i])
					: javaParameters[i].getParameterizedType();
			if (isObject(declared)) {
				// a converter of Object named by @PlsqlConvert has its own refusal, which says more
				RoutineMetadata.converterOf(method, javaParameters[i], converters);
				throw new PlsqlMappingException(nameOf(params.get(i)) + " is " + objectRefusal(params.get(i), declared));
			}
		}
		java.lang.reflect.Type returned = ReturnType.of(method) == void.class ? null : ReturnType.genericOf(method);
		if (isObject(returned)) {
			RoutineMetadata.converterOfReturn(method, converters);
			routine.returnValue().ifPresent(value -> {
				throw new PlsqlMappingException(nameOf(value) + " is " + objectRefusal(value, returned));
			});
		}
	}

	/**
	 * Whether {@code declared} says nothing of the value: {@code Object}, or a type variable or a wildcard bounded by it
	 * alone, which compiles to {@code Object}.
	 */
	public static boolean isObject(java.lang.reflect.Type declared) {
		if (declared instanceof java.lang.reflect.TypeVariable<?> variable) {
			return variable.getBounds().length == 1 && variable.getBounds()[0] == Object.class;
		}
		if (declared instanceof java.lang.reflect.WildcardType wildcard) {
			return wildcard.getLowerBounds().length == 0 && wildcard.getUpperBounds()[0] == Object.class;
		}
		return declared == Object.class;
	}

	/** How a refusal names what was declared, after "not": {@code Object}, or the type variable, {@code T}. */
	private static String declaredName(java.lang.reflect.Type declared) {
		return declared instanceof Class<?> ? "Object" : declared.getTypeName();
	}

	/** As the subject of "would leave": {@code Object}, or {@code T, a type variable,}. */
	private static String subject(java.lang.reflect.Type declared) {
		return declared instanceof java.lang.reflect.TypeVariable<?> ? declared.getTypeName() + ", a type variable,"
				: declared instanceof java.lang.reflect.WildcardType ? declared.getTypeName() + ", a wildcard,"
						: "Object";
	}

	/** Why {@code Object} does not fit the argument, and what to declare, after "is". */
	private String objectRefusal(Argument argument, java.lang.reflect.Type declared) {
		String not = declaredName(declared);
		if (argument.isStruct()) {
			return argument.compositeType(routine.schema()).bindName().replace("\"", "") + ", "
					+ compositeNotObject(declared);
		}
		if (argument.isCollection()) {
			return "a collection, " + (argument.typeSubname() != null ? argument.typeName() + "." + argument.typeSubname()
					: argument.typeName()) + "; declare List<T> or T[], of what it holds, not " + not;
		}
		if (argument.isCursor()) {
			return "a cursor; declare List<T>, of its rows, not " + not;
		}
		if (argument.isJson()) {
			return "Oracle's JSON type; " + JSON_NOT_OBJECT.replace(", not Object", ", not " + not);
		}
		OracleScalar scalar = new OracleScalar(argument.dataType(), argument.plsType(), null, null);
		return scalarNotObject(scalar.shown(), scalar, declared);
	}

	/** Why a composite is refused in an {@code Object}, after its name. */
	public static final String COMPOSITE_NOT_OBJECT = "a composite type; declare its record or JavaBean, not Object";

	/** As {@link #COMPOSITE_NOT_OBJECT}, naming what was declared, {@code Object} or a type variable. */
	public static String compositeNotObject(java.lang.reflect.Type declared) {
		return COMPOSITE_NOT_OBJECT.replace(", not Object", ", not " + declaredName(declared));
	}

	/** What to declare for a JSON value, instead of {@code Object}. */
	public static final String JSON_NOT_OBJECT = "declare String for its text, Map<String, Object> for an object,"
			+ " List<Object> for an array, or PlsqlJson, not Object";

	/**
	 * Why a scalar is refused in an {@code Object}, after "is": {@code a DATE, and Object would leave its Java type to
	 * the driver; declare LocalDateTime or LocalDate, not Object}; for a type variable, {@code and T, a type variable,
	 * would leave ...; ..., not T}.
	 */
	public static String scalarNotObject(String shown, OracleScalar scalar, java.lang.reflect.Type declared) {
		return articled(shown) + ", and " + subject(declared) + " would leave its Java type to the driver; declare "
				+ OracleScalar.either(scalar.javaTypesToDeclare()) + ", not " + declaredName(declared);
	}

	/**
	 * As {@link #scalarNotObject}, for an element of a collection or a one-column cursor: {@code List<Object>} would
	 * leave the elements' Java type to the driver; {@code declare List<LocalDateTime>, not List<Object>}.
	 */
	public static String elementNotObject(OracleScalar scalar, String declared) {
		return "and " + declared + " would leave its elements' Java type to the driver; declare "
				+ OracleScalar.either(scalar.javaTypesToDeclare().stream().map(t -> "List<" + t + ">").toList())
				+ ", not " + declared;
	}

	/** A declared type as the code says it: {@code List<Object>}, not {@code java.util.List<java.lang.Object>}. */
	public static String simpleNameOf(java.lang.reflect.Type type) {
		return type.getTypeName().replaceAll("\\b[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*\\.(?=[A-Z])", "");
	}

	/** {@code a DATE}, {@code an INTERVAL DAY TO SECOND}, {@code an NCLOB}. */
	public static String articled(String type) {
		// NVARCHAR2, NCHAR and NCLOB are spelled out, "en"
		boolean vowel = "AEIOU".indexOf(Character.toUpperCase(type.charAt(0))) >= 0
				|| type.startsWith("NVARCHAR") || type.startsWith("NCHAR") || type.startsWith("NCLOB");
		return (vowel ? "an " : "a ") + type;
	}

	/**
	 * A cursor is read whole during the call and never sent (#358): a cursor {@code IN} or {@code IN OUT} would have to be
	 * open, on the call's own connection, and not yet fetched, which a {@code List} is not, nor anything Penitent hands
	 * out. Whatever the Java type, so before anything else looks at it; it failed in the driver ({@code ORA-17004},
	 * {@code ORA-17012}, {@code ORA-17018}). Sending one by value is #364.
	 */
	public void requireCursorsNotSent(Method method) {
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = routine.parameters();
		for (int i = 0; i < javaParameters.length && i < params.size(); i++) {
			Argument param = params.get(i);
			if (param.isCursor() && param.isIn()) {
				throw new PlsqlMappingException(nameOf(param) + " is an " + (param.isOut() ? "IN OUT" : "IN")
						+ " cursor, which Penitent reads but never sends: open it in a @PlsqlBlock and hand it to the"
						+ " routine, as in declare c sys_refcursor; begin open c for select ...; :result :="
						+ " pkg.routine(c); end;, or send the rows as a TABLE OF collection and open the cursor over"
						+ " table(:rows) in the block");
			}
		}
	}

	/**
	 * Oracle's {@code XMLTYPE}, which Penitent does not carry yet (#122), refused in a parameter or the return value
	 * (#386): before, {@code validate} passed, and the call failed with {@code PLS-00306} or {@code PLS-00382}, sent
	 * and asked for as text, whatever the Java type and with Oracle's XML jars too.
	 */
	public void requireNoXmlType(Method method, int database) {
		List<Argument> parameters = routine.parameters();
		for (int i = 0; i < parameters.size(); i++) {
			Argument argument = parameters.get(i);
			if (!argument.isXmlType()) {
				continue;
			}
			Class<?> javaType = i < method.getParameterCount() ? method.getParameterTypes()[i] : null;
			if (javaType != null && Argument.isJsonDocument(javaType)) {
				// a JSON document, not XML: said so, rather than how to send XML (#437)
				throw new PlsqlMappingException(nameOf(argument) + " is Oracle's XMLTYPE, and a "
						+ javaType.getSimpleName() + " is a JSON document, not XML: it goes to "
						+ RoutineMetadata.jsonType(database) + ", or, as a PlsqlJson, to a CLOB or a VARCHAR2 as its"
						+ " text; declare such a parameter in a routine of the application");
			}
			throw new PlsqlMappingException(nameOf(argument) + " is " + XML_TYPE + ": " + XML_TYPE_WAY_OUT);
		}
		routine.returnValue().filter(Argument::isXmlType).ifPresent(value -> {
			throw new PlsqlMappingException(nameOf(value) + " is " + XML_TYPE + ": " + XML_TYPE_WAY_OUT);
		});
	}

	/**
	 * A type Penitent does not {@linkplain Argument#isCarried carry}, as {@code BFILE}, a {@code REF} or a
	 * {@code VECTOR}, in a parameter the call binds or the return value, refused before the call (#490). Before, it
	 * was bound as text, the default of every type the binding did not name, and failed at the database with
	 * {@code PLS-00306} or {@code PLS-00382}; and a type that Penitent does carry, left out of the binding, went as
	 * text with no error, as {@code PLS_INTEGER} did (#488). A parameter left out of the call, with {@code DEFAULT}, is
	 * not bound, and may be of any type. {@code XMLTYPE} has its own refusal, {@link #requireNoXmlType()}.
	 */
	public void requireTypesCarried(int givenParameterCount) {
		List<Argument> params = routine.parameters();
		for (Argument argument : params.subList(0, Math.min(givenParameterCount, params.size()))) {
			if (!argument.isCarried()) {
				throw notCarried(argument);
			}
		}
		routine.returnValue().filter(value -> !value.isCarried()).ifPresent(value -> {
			throw notCarried(value);
		});
	}

	private PlsqlMappingException notCarried(Argument argument) {
		String type = argument.dataType();
		String wayOut = switch (type) {
			case "VECTOR" -> "call the routine from a @PlsqlBlock that converts the vector's text, with TO_VECTOR(:v) to"
					+ " send it and FROM_VECTOR(...) to read it, as in :result := FROM_VECTOR(pkg.routine(TO_VECTOR(:v)))";
			case "BFILE" -> "call the routine from a @PlsqlBlock that names the file with BFILENAME(:dir, :name) to send"
					+ " it, or reads it with DBMS_LOB, as in :result := pkg.routine(BFILENAME(:dir, :name))";
			case "REF" -> "call the routine from a @PlsqlBlock that selects REF(t) of the row to send it, or DEREF(...)"
					+ " of the one it gets to read it";
			default -> "declare it a type Penitent carries in a routine of the application, or call the routine from a"
					+ " @PlsqlBlock that converts it to one";
		};
		return new PlsqlMappingException(nameOf(argument) + " is a " + type + ", which Penitent does not carry: " + wayOut);
	}

	/** What {@code XMLTYPE} is, for every refusal of it. */
	public static final String XML_TYPE = "Oracle's XMLTYPE, which Penitent does not carry yet";

	private static final String XML_TYPE_WAY_OUT = "declare it a CLOB or a VARCHAR2 in a routine of the application,"
			+ " or call the routine from a @PlsqlBlock that converts the document's text, with XMLTYPE(:doc) to send it"
			+ " and getClobVal() to read it, as in :result := pkg.routine(XMLTYPE(:doc)).getClobVal()";

	public void requireCollectionsToBeSupported(Method method, TypeDescriptions types, Dictionary dictionary, PlsqlConverters converters) {
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = routine.parameters();

		for (int i = 0; i < javaParameters.length; i++) {
			Argument param = params.get(i);
			if ("PL/SQL TABLE".equals(param.dataType())) {
				requireIndexBySupported(types, dictionary, param, OutParameters.isDeclaredBy(javaParameters[i])
						? OutParameters.valueTypeOf(javaParameters[i])
						: javaParameters[i].getParameterizedType());
				// sent through a block, which puts each value at its key, or a List's from 1 (#227)
				requireReadableIndexBy(method, param, param.name(), OutParameters.valueTypeOf(javaParameters[i]),
						RoutineMetadata.converterOf(method, javaParameters[i], converters), types, dictionary);
			}
		}
		if (ReturnType.of(method) != void.class) {
			routine.returnValue().filter(value -> "PL/SQL TABLE".equals(value.dataType())).ifPresent(value -> {
				requireIndexBySupported(types, dictionary, value, ReturnType.genericOf(method));
				requireReadableIndexBy(method, value, "the return value", ReturnType.genericOf(method),
						RoutineMetadata.converterOfReturn(method, converters), types, dictionary);
			});
		}
		// after an INDEX BY VARCHAR2's refusal, which says why a Map of its keys is not read either
		for (int i = 0; i < javaParameters.length; i++) {
			if (isIndexedByText(types, dictionary, params.get(i))) {
				continue;
			}
			requireMapToFit(params.get(i), OutParameters.isDeclaredBy(javaParameters[i])
					? OutParameters.valueTypeOf(javaParameters[i])
					: javaParameters[i].getParameterizedType(), OutParameters.isDeclaredBy(javaParameters[i]));
		}
		if (ReturnType.of(method) != void.class) {
			routine.returnValue().filter(value -> !isIndexedByText(types, dictionary, value))
					.ifPresent(value -> requireMapToFit(value, ReturnType.genericOf(method), true));
		}
	}

	/** Whether {@code argument} is an {@code INDEX BY VARCHAR2}, whose keys are text. */
	private boolean isIndexedByText(TypeDescriptions types, Dictionary dictionary, Argument argument) {
		if (!argument.isIndexBy()) {
			return false;
		}
		String indexBy = RoutineMetadata.indexByOf(types, dictionary, argument.ownerOr(routine.schema()),
				argument.typeName(), argument.typeSubname());
		return indexBy != null && indexBy.contains("CHAR");
	}

	/**
	 * An {@code INDEX BY VARCHAR2} crosses through a block (#227, phase 3a) of a scalar a {@code DBMS_SQL} table carries,
	 * as a {@code Map<String, V>}, read into a {@code LinkedHashMap} in Oracle's order of its keys, or a
	 * {@code TreeMap}: its keys are its data, so a {@code List} is refused, and a {@code Map} of other keys. One of a
	 * RECORD, an OBJECT, a {@code %ROWTYPE} or a collection, phase 3b's, is refused, and of a scalar no table carries.
	 */
	private void requireIndexBySupported(TypeDescriptions types, Dictionary dictionary, Argument argument,
			java.lang.reflect.Type declared) {
		if (!isIndexedByText(types, dictionary, argument)) {
			return;
		}
		io.github.rponte.penitent.internal.convert.CollectionType collection = RoutineMetadata.collectionTypeOf(types,
				dictionary, argument, routine.schema());
		String what = nameOf(argument) + " is " + argument.typeName() + "." + argument.typeSubname() + ", INDEX BY "
				+ collection.indexBy() + " of " + collection.elementTypeName();
		String wayOut = ": expose a routine with a TABLE OF collection or a cursor, or call the routine via @PlsqlBlock"
				+ " with scalars";
		if (collection.scalar() == null) {
			throw new PlsqlMappingException(what + ", and an INDEX BY VARCHAR2 crosses only of a scalar, as a"
					+ " Map<String, V>, not yet of a RECORD, an OBJECT, a %ROWTYPE or a collection" + wayOut);
		}
		if (io.github.rponte.penitent.internal.driver.IndexByText.Values.of(collection.scalar()) == null) {
			io.github.rponte.penitent.internal.convert.OracleScalar element = collection.scalar();
			String why = element.isRaw() && !element.isLongRaw()
					? ", a RAW longer than " + io.github.rponte.penitent.internal.driver.IndexByText.LONGEST_RAW
							+ " bytes, whose hexadecimal does not fit DBMS_SQL.VARCHAR2A"
					: element.isNationalText()
							? ", a national text longer than "
									+ io.github.rponte.penitent.internal.driver.IndexByText.LONGEST_NATIONAL
									+ " characters, whose UTF-8 in hexadecimal does not fit DBMS_SQL.VARCHAR2A"
							: ", which no DBMS_SQL table carries without a loss";
			throw new PlsqlMappingException(what + why + ", and an INDEX BY VARCHAR2 crosses only of a scalar one"
					+ " does" + wayOut);
		}
		Class<?> raw = declared instanceof java.lang.reflect.ParameterizedType parameterized
				? (Class<?>) parameterized.getRawType()
				: declared instanceof Class<?> c ? c : null;
		if (raw == null || !java.util.Map.class.isAssignableFrom(raw)) {
			throw new PlsqlMappingException(what + ", whose keys are its data, which a "
					+ (raw == null ? String.valueOf(declared) : raw.getSimpleName())
					+ " would drop: declare Map<String, V>");
		}
		boolean read = argument.isOut() || argument.isReturnValue();
		if (read && raw != java.util.Map.class && raw != java.util.SortedMap.class && raw != java.util.TreeMap.class) {
			throw new PlsqlMappingException(what + ", which is read with its keys into a LinkedHashMap, in Oracle's"
					+ " order, or a TreeMap: declare Map<String, V>, or SortedMap<String, V>, not "
					+ raw.getSimpleName());
		}
		java.lang.reflect.Type key = declared instanceof java.lang.reflect.ParameterizedType parameterized
				&& parameterized.getActualTypeArguments().length == 2 ? parameterized.getActualTypeArguments()[0] : null;
		if (key != String.class) {
			throw new PlsqlMappingException(what + ", whose keys are String, not "
					+ (key == null ? "undeclared" : RoutineValidation.simpleNameOf(key)) + ": declare Map<String, V>");
		}
	}

	/**
	 * A collection Java declares a {@code Map}, read or sent with its keys (#227): only an {@code INDEX BY}, whose keys,
	 * a {@code PLS_INTEGER}'s, are an {@code Integer}; read into a {@code Map}, a {@code LinkedHashMap} in the order of
	 * its keys, or a {@code SortedMap}, a {@code TreeMap}. Anything else Java declares a {@code Map}, as a JSON
	 * document, is not a collection, and not looked at here.
	 */
	private void requireMapToFit(Argument argument, java.lang.reflect.Type declared, boolean read) {
		Class<?> raw = declared instanceof java.lang.reflect.ParameterizedType parameterized
				? (Class<?>) parameterized.getRawType()
				: declared instanceof Class<?> c ? c : null;
		if (raw == null || !java.util.Map.class.isAssignableFrom(raw) || !argument.isCollection()) {
			return;
		}
		if (!argument.isIndexBy()) {
			throw new PlsqlMappingException(nameOf(argument) + " is " + argument.collectionBindName().replace("\"", "")
					+ ", a collection that is not an INDEX BY, which has no keys for a Map; declare List<T>");
		}
		if (read && raw != java.util.Map.class && raw != java.util.SortedMap.class && raw != java.util.TreeMap.class) {
			throw new PlsqlMappingException(nameOf(argument) + " is INDEX BY, which is read with its keys into a"
					+ " LinkedHashMap, in their order, or a TreeMap: declare Map<Integer, V>, or SortedMap<Integer, V>,"
					+ " not " + raw.getSimpleName());
		}
		java.lang.reflect.Type key = declared instanceof java.lang.reflect.ParameterizedType parameterized
				&& parameterized.getActualTypeArguments().length == 2 ? parameterized.getActualTypeArguments()[0] : null;
		if (key != Integer.class) {
			throw new PlsqlMappingException(nameOf(argument) + " is INDEX BY PLS_INTEGER, whose keys are Integer, not "
					+ (key == null ? "undeclared" : RoutineValidation.simpleNameOf(key)) + ": declare Map<Integer, V>");
		}
	}

	private void requireReadableIndexBy(Method method, Argument argument, String name, java.lang.reflect.Type declared,
			AppliedConverter applied, TypeDescriptions types, Dictionary dictionary) {
		String refusal = indexByRefusal(applied != null && applied.elementWise() ? applied.databaseType()
				: RoutineMetadata.elementOrValueClassOf(declared),
				RoutineMetadata.elementTypeNameOf(types, dictionary, argument, routine.schema()));
		if (refusal != null) {
			throw new PlsqlMappingException(nameOf(argument) + ": " + refusal);
		}
	}

	/**
	 * The element of a collection lives in another dictionary query, so this validation only runs
	 * when the routine is described, and only for a date element, the only kind it rejects.
	 */
	public void requireTemporalElementsToAgree(Method method, TypeDescriptions types, Dictionary dictionary, PlsqlConverters converters) {
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = routine.parameters();

		for (int i = 0; i < javaParameters.length; i++) {
			java.lang.reflect.Type declared = OutParameters.isDeclaredBy(javaParameters[i])
					? OutParameters.valueTypeOf(javaParameters[i])
					: javaParameters[i].getParameterizedType();
			requireTemporalElementToAgree(method, params.get(i), declared,
					RoutineMetadata.converterOf(method, javaParameters[i], converters), types, dictionary, converters);
		}
		if (ReturnType.of(method) != void.class) {
			AppliedConverter applied = RoutineMetadata.converterOfReturn(method, converters);
			routine.returnValue().ifPresent(value -> requireTemporalElementToAgree(method, value,
					ReturnType.genericOf(method), applied, types, dictionary, converters));
		}
	}

	/**
	 * A converter only applies to a scalar value. In an OBJECT, RECORD or cursor, it is the attributes
	 * and columns that each have their own. For a collection, it must be per element, and the element
	 * must be a scalar.
	 */
	public void requireConvertersToFit(Method method, TypeDescriptions types, Dictionary dictionary, PlsqlConverters converters) {
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = routine.parameters();

		for (int i = 0; i < javaParameters.length; i++) {
			requireConverterToFit(method, params.get(i),
					RoutineMetadata.converterOf(method, javaParameters[i], converters), types, dictionary);
		}
		if (ReturnType.of(method) != void.class) {
			AppliedConverter applied = RoutineMetadata.converterOfReturn(method, converters);
			routine.returnValue().ifPresent(value -> requireConverterToFit(method, value, applied, types, dictionary));
		}
	}

	private void requireConverterToFit(Method method, Argument argument, AppliedConverter applied,
			TypeDescriptions types, Dictionary dictionary) {
		if (applied == null) {
			return;
		}
		// a cursor of scalars takes the converter of its element, as a collection of scalars does
		boolean fits = !argument.isStruct()
				&& (argument.isCollection() || argument.isCursor()) == applied.elementWise()
				&& (!argument.isCollection()
						|| RoutineMetadata.collectionTypeOf(types, dictionary, argument, routine.schema()).holdsScalars());
		if (!fits) {
			throw new PlsqlMappingException(nameOf(argument) + " is "
					+ argument.dataType() + ", and a converter only applies to a scalar value, or to the"
					+ " scalar elements of a collection");
		}
	}

	private void requireTemporalElementToAgree(Method method, Argument argument, java.lang.reflect.Type declared,
			AppliedConverter applied, TypeDescriptions types, Dictionary dictionary, PlsqlConverters converters) {
		Class<?> element = applied != null && applied.elementWise() ? applied.databaseType()
				: RoutineMetadata.elementClassOf(declared);
		// an element declared Object, or a type variable, of a collection of scalars: refused by the declaration (#441)
		if (argument.isCollection() && declared != null && applied == null
				&& isObject(RoutineMetadata.elementTypeOf(declared))) {
			CollectionType collection = RoutineMetadata.collectionTypeOf(types, dictionary, argument, routine.schema());
			if (collection.holdsScalars() && collection.scalar() != null) {
				throw new PlsqlMappingException(nameOf(argument) + " is " + collection.bindName().replace("\"", "")
						+ ", a collection of " + collection.scalar().shown() + ", "
						+ elementNotObject(collection.scalar(), simpleNameOf(declared)));
			}
		}
		if (!argument.isCollection() || element == null) {
			return;
		}
		String oracleElement = RoutineMetadata.elementTypeNameOf(types, dictionary, argument, routine.schema());
		// a date or a time in a collection of texts, both ways (#199): sent only by an IN, read by the others
		OracleScalar scalar = OracleScalar.of(oracleElement);
		// an element of a type Penitent does not carry, which was written as its toString() (#206)
		String unknown = TextConversions.unknownRefusal(scalar, element, ConverterLookup.javaTypes(converters));
		if (unknown != null) {
			throw new PlsqlMappingException(nameOf(argument) + " is a collection whose element is " + unknown);
		}
		// the driver describes a LONG RAW element with no room, and refuses any value sent (#124); read, it works
		if (argument.isIn() && scalar.isLongRaw()) {
			throw new PlsqlMappingException(nameOf(argument) + " is a collection whose element is a LONG RAW, which the"
					+ " driver does not send, ORA-17072 whatever its size: declare the element a RAW(32767) or a BLOB;"
					+ " a collection of LONG RAW read works");
		}
		// an IN OUT's elements are sent and read: what both take (#507)
		String textRefusal = argument.isIn() ? OracleType.of(scalar).refusal(element, Direction.SENT) : null;
		if (textRefusal == null && argument.isOut()) {
			textRefusal = OracleType.of(scalar).refusal(element, Direction.READ);
		}
		if (textRefusal != null) {
			throw new PlsqlMappingException(nameOf(argument) + " is a collection whose element is " + textRefusal);
		}
		// java.util.Date, java.sql.Date and Timestamp too, as for a parameter and an attribute (#204)
		if (!Temporal.class.isAssignableFrom(element) && !java.util.Date.class.isAssignableFrom(element)) {
			return;
		}
		String refusal = OracleType.of(scalar).timeZoneRefusal(element);
		if (refusal != null) {
			throw new PlsqlMappingException(nameOf(argument) + " is a collection of " + oracleElement + ", and "
					+ refusal);
		}
	}

	/**
	 * Why the Java element type does not fit the levels of an Oracle collection, or {@code null} if it
	 * does: a collection of collections is a {@code List} of {@code List}s (or arrays), level by level,
	 * and a collection of scalars or composites does not take a {@code List} as its element. Without a
	 * generic type to look at, there is nothing to compare.
	 */
	public static String nestingRefusal(CollectionType collection, java.lang.reflect.Type javaElement) {
		CollectionType level = collection;
		java.lang.reflect.Type element = javaElement;
		while (element != null) {
			boolean javaNested = isJavaCollection(element);
			if (level.collectionElement() != null && !javaNested) {
				return level.bindName() + " holds collections (" + level.collectionElement().bindName()
						+ "), so its Java element must be a List or an array, not " + element.getTypeName();
			}
			if (level.collectionElement() == null && javaNested) {
				return level.bindName() + " holds " + (level.compositeElement() != null
						? level.compositeElement().bindName() : "scalars")
						+ ", not collections, so its Java element cannot be " + element.getTypeName();
			}
			if (level.collectionElement() == null) {
				return null;
			}
			level = level.collectionElement();
			element = RoutineMetadata.elementTypeOf(element);
		}
		return null;
	}

	private static boolean isJavaCollection(java.lang.reflect.Type type) {
		Class<?> raw = type instanceof java.lang.reflect.ParameterizedType parameterized
				? (Class<?>) parameterized.getRawType()
				: type instanceof Class<?> c ? c : null;
		return type instanceof java.lang.reflect.GenericArrayType
				|| (raw != null && (Collection.class.isAssignableFrom(raw) || (raw.isArray() && raw != byte[].class)));
	}

	/**
	 * Checked when the routine is described: otherwise an inner {@code Array} would be read as a scalar,
	 * or a {@code List} sent as one, with a driver message that does not say which level is wrong.
	 */
	public void requireNestingToAgree(Method method, TypeDescriptions types, Dictionary dictionary) {
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = routine.parameters();

		for (int i = 0; i < javaParameters.length; i++) {
			if (params.get(i).isCollection()) {
				java.lang.reflect.Type declared = OutParameters.isDeclaredBy(javaParameters[i])
						? OutParameters.valueTypeOf(javaParameters[i])
						: javaParameters[i].getParameterizedType();
				requireNestingToAgree(method, params.get(i), declared, types, dictionary,
						javaParameters[i].getAnnotation(PlsqlBoolean.class));
			}
		}
		if (ReturnType.of(method) != void.class) {
			routine.returnValue().filter(Argument::isCollection)
					.ifPresent(value -> requireNestingToAgree(method, value, ReturnType.genericOf(method), types, dictionary,
							method.getAnnotation(PlsqlBoolean.class)));
		}
	}

	private void requireNestingToAgree(Method method, Argument argument, java.lang.reflect.Type declared,
			TypeDescriptions types, Dictionary dictionary, PlsqlBoolean literals) {
		CollectionType collection = RoutineMetadata.collectionTypeOf(types, dictionary, argument, routine.schema());
		String refusal = declared == null ? null : nestingRefusal(collection, RoutineMetadata.elementTypeOf(declared));
		if (refusal != null) {
			throw new PlsqlMappingException(nameOf(argument) + ": " + refusal);
		}
		// a literal that is not a number, for a collection of numbers (#197), at any depth: its innermost element (#559)
		CollectionType innermost = collection.innermost();
		String literalRefusal = innermost.scalar() != null && innermost.scalar().isNumber()
				? BooleanStrategy.numericLiteralRefusal(literals) : null;
		if (literalRefusal != null) {
			throw new PlsqlMappingException(nameOf(argument) + ": an element of " + innermost.bindName().replace("\"", "")
					+ " is " + innermost.scalarElement() + ", and " + literalRefusal);
		}
	}
}
