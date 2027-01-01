package io.github.rponte.penitent.internal.metadata;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.math.BigDecimal;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.stream.Collectors;

import io.github.rponte.penitent.internal.convert.CollectionType;
import io.github.rponte.penitent.internal.convert.CompositeType;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlParam;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.AppliedConverter;
import io.github.rponte.penitent.internal.convert.ConverterLookup;
import io.github.rponte.penitent.internal.convert.JsonCodec;
import io.github.rponte.penitent.json.PlsqlJson;
import io.github.rponte.penitent.internal.driver.BlockCarrier;
import io.github.rponte.penitent.internal.driver.Carrier;
import io.github.rponte.penitent.internal.driver.Carriers;

/**
 * The signature of a routine, read from the Oracle data dictionary.
 *
 * <p>The dictionary is the source of truth: the Java interface declares the intent, and
 * {@link RoutineValidation} checks it against what this class read. That is why no type name or
 * {@code java.sql.Types} constant has to be written anywhere: {@code ALL_ARGUMENTS} already has
 * everything, including {@code type_name} for composite parameters.
 */
public record RoutineMetadata(String schema, String packageName, String routineName, List<Argument> arguments,
		boolean byName, String via) {

	/** The arguments as a list nobody changes, which {@link #parameters()} hands out a view of. */
	public RoutineMetadata {
		arguments = List.copyOf(arguments);
	}

	/**
	 * {@code via}, when not {@code null}, is the object as the interface named it, a synonym, quoted as a call names it:
	 * the call goes through it, as PL/SQL's does, so that a synonym pointed elsewhere, as a blue/green deploy does,
	 * takes the next call there (#184, A4). The routine is still described, and its types bound, at its real place,
	 * {@code schema} and {@code packageName}: the dictionary only knows real names.
	 */
	public RoutineMetadata(String schema, String packageName, String routineName, List<Argument> arguments,
			boolean byName) {
		this(schema, packageName, routineName, arguments, byName, null);
	}


	/**
	 * A row of {@code ALL_ARGUMENTS}. {@code typeName} is only filled in for a composite type, and
	 * {@code position == 0} with {@code name == null} is the function's <b>return value</b>, not a
	 * parameter, a detail that costs a wrong arity to anyone who does not know it.
	 */
	public record Argument(int position, String name, String dataType, String inOut, String typeOwner, String typeName,
			String typeSubname, boolean defaulted, String plsType, Integer precision, Integer scale,
			OracleType declaredType) {

		/**
		 * {@code precision} and {@code scale}: {@code DATA_PRECISION} and {@code DATA_SCALE}, an INTERVAL's (#199).
		 * {@code declaredType}: the type of its {@code DATA_TYPE} and {@code PLS_TYPE}, resolved once, as the argument is
		 * described, which the checks of each call ask (#598).
		 */
		public Argument(int position, String name, String dataType, String inOut, String typeOwner, String typeName,
				String typeSubname, boolean defaulted, String plsType, Integer precision, Integer scale) {
			this(position, name, dataType, inOut, typeOwner, typeName, typeSubname, defaulted, plsType, precision, scale,
					dataType == null ? null : OracleType.of(new OracleScalar(dataType, plsType, null, null)));
		}

		public Argument(int position, String name, String dataType, String inOut, String typeOwner, String typeName,
				String typeSubname, boolean defaulted, String plsType) {
			this(position, name, dataType, inOut, typeOwner, typeName, typeSubname, defaulted, plsType, null, null);
		}

		/**
		 * {@code plsType} is {@code ALL_ARGUMENTS.PLS_TYPE}, the PL/SQL type as declared, which tells an {@code INTEGER}
		 * from a {@code NUMBER}, both of {@code DATA_TYPE} {@code NUMBER}; or {@code null} (#199).
		 */
		public Argument(int position, String name, String dataType, String inOut, String typeOwner, String typeName,
				String typeSubname, boolean defaulted) {
			this(position, name, dataType, inOut, typeOwner, typeName, typeSubname, defaulted, null);
		}

		/**
		 * The {@code PLS_TYPE} the description gives a {@code %ROWTYPE} argument no table fits, on a database whose
		 * dictionary lists no package's cursors, as Oracle 11.2, without {@code ALL_PLSQL_TYPES}: so that its refusal
		 * says so, not that the package has no cursor of its columns, which was not looked for (#685, #687).
		 */
		public static final String UNLISTED_CURSORS = "UNLISTED CURSORS";

		public boolean isReturnValue() {
			return position == 0;
		}

		/** OBJECT, PL/SQL RECORD and %ROWTYPE: everything that travels as a {@code Struct}. */
		public boolean isStruct() {
			return "OBJECT".equals(dataType) || "PL/SQL RECORD".equals(dataType);
		}

		/** {@code PL/SQL TABLE} is how the dictionary spells an {@code INDEX BY}. */
		public boolean isCollection() {
			return "TABLE".equals(dataType) || "VARRAY".equals(dataType) || "PL/SQL TABLE".equals(dataType);
		}

		/** An {@code INDEX BY} table, which the dictionary spells {@code PL/SQL TABLE}. */
		public boolean isIndexBy() {
			return "PL/SQL TABLE".equals(dataType);
		}

		/**
		 * The dictionary says the routine returns a {@code REF CURSOR}, and nothing more: the
		 * columns are in the routine's body, not in its signature. See
		 * {@link io.github.rponte.penitent.internal.binding.CursorBinding}.
		 */
		public boolean isCursor() {
			return "REF CURSOR".equals(dataType);
		}

		/** A JSON document in Java: a {@code Map}, a {@code List} or a {@code PlsqlJson}, which no XMLTYPE takes. */
		public static boolean isJsonDocument(Class<?> javaType) {
			return Map.class.isAssignableFrom(javaType) || Collection.class.isAssignableFrom(javaType)
					|| javaType == PlsqlJson.class;
		}

		/**
		 * Oracle's {@code XMLTYPE}, which the dictionary gives as {@code OPAQUE/XMLTYPE}, as 11.2.0.2 XE's
		 * {@code UNDEFINED} is read (#734): not carried yet (#122).
		 */
		public boolean isXmlType() {
			return "OPAQUE/XMLTYPE".equals(dataType);
		}

		/**
		 * The name JDBC addresses the <b>collection</b> by, and the same rule as for a RECORD
		 * applies: when declared in a package spec, it is qualified with the package.
		 *
		 * <p>Collections declared in a package spec are common in real schemas, and for them the bare
		 * name does not resolve: it gives {@code ORA-17074: Invalid name pattern}. The element is a
		 * different identifier, resolved in {@link #elementTypeOf}.
		 */
		public String collectionBindName() {
			if (typeOwner != null) {
				// with every part in quotes when one of them needs quotes, as CompositeType.qualified explains
				return typeSubname != null ? CompositeType.qualified(typeOwner, typeName, typeSubname)
						: CompositeType.qualified(typeOwner, null, typeName);
			}
			return typeSubname != null ? typeName + "." + typeSubname : typeName;
		}

		/**
		 * How to address this argument's composite type, derived from the dictionary.
		 *
		 * <p>This is the rule that unlocks PL/SQL RECORD and %ROWTYPE, and it comes entirely from
		 * {@code type_name}/{@code type_subname}:
		 *
		 * <ul>
		 *   <li>OBJECT → the {@code type_name} itself;
		 *   <li>package spec RECORD → {@code PACKAGE.RECORD}, because since 12.1 a PL/SQL type
		 *       declared in a spec is addressable that way;
		 *   <li>table {@code %ROWTYPE} → {@code TABLE%ROWTYPE}, with the literal suffix. The
		 *       {@code type_subname} is null here, which can make it look as if there were no name
		 *       to qualify.
		 * </ul>
		 */
		public CompositeType compositeType(String routineSchema) {
			String owner = ownerOr(routineSchema);
			if ("OBJECT".equals(dataType)) {
				return new CompositeType(CompositeType.Kind.OBJECT, owner, null, typeName, typeName);
			}
			if ("PL/SQL RECORD".equals(dataType)) {
				if (typeName == null && typeSubname == null) {
					throw new PlsqlMappingException(UNLISTED_CURSORS.equals(plsType) ? rowtypeAmongUnlistedCursors(name)
							: unnamedRowtype(name));
				}
				if (typeSubname != null && "ROWTYPE".equals(plsType)) {
					// a cursor's %ROWTYPE: the dictionary names the package and the cursor, from 18c on (#350)
					return CompositeType.cursorRowtype(owner, typeName, typeSubname);
				}
				return typeSubname != null
						? new CompositeType(CompositeType.Kind.PLSQL_RECORD, owner, typeName, typeSubname,
								typeName + "." + typeSubname)
						: new CompositeType(CompositeType.Kind.ROWTYPE, owner, null, typeName,
								typeName + "%ROWTYPE");
			}
			throw new PlsqlMappingException(name + " is " + dataType + ", not a composite type");
		}

		/**
		 * Why a {@code %ROWTYPE} argument whose table the dictionary does not name is refused: before 18c, as on Oracle
		 * 12.2, {@code ALL_ARGUMENTS} leaves {@code TYPE_OWNER} and {@code TYPE_NAME} empty for a parameter or a return
		 * value of a table's, a view's or a cursor's {@code %ROWTYPE}, and lists only its columns, while the driver
		 * binds a RECORD by the name of its type (#340). The dictionary names, for such an argument, a table or a
		 * cursor of its columns' exact types, precision, scale and length included, when it finds one (#351, #350,
		 * #429); without it, or with one whose precision the dictionary does not give, as a cursor's {@code FLOAT},
		 * which bound as one of another precision would lose digits without an error, nothing tells which, so it is
		 * not guessed. A collection of {@code %ROWTYPE} is named, in {@code ALL_PLSQL_COLL_TYPES}, and works.
		 */
		static String unnamedRowtype(String argument) {
			return (argument == null ? "the return value" : argument) + " is a %ROWTYPE, and this database's dictionary"
					+ " does not record of which table, view or cursor, as before Oracle 18c, nor has the package a"
					+ " table, a view or a cursor of the same columns, of the same precision, scale and length, that"
					+ " this user can see, or only one whose precision the dictionary does not give, as a cursor's FLOAT,"
					+ " which bound as another would lose digits, so the driver cannot bind it: declare a RECORD type in"
					+ " the package's spec, with the same fields, or an OBJECT type, and use it for this parameter. A"
					+ " collection of %ROWTYPE works";
		}

		/**
		 * Why a {@code %ROWTYPE} argument no table fits is refused on Oracle 11.2: as before 18c, {@code ALL_ARGUMENTS}
		 * does not name its table, view or cursor, and 11.2 has no {@code ALL_PLSQL_TYPES}, new in 12.1, to list the
		 * package's cursors, so a cursor of its columns is not looked for (#451, #685). Its cursors are listed only by
		 * PL/Scope, for a package compiled with it, which the library does not read yet (#687). A collection of
		 * {@code %ROWTYPE} is refused on 11.2 too, as its element is not named either.
		 */
		static String rowtypeAmongUnlistedCursors(String argument) {
			return (argument == null ? "the return value" : argument) + " is a %ROWTYPE, and Oracle 11.2's dictionary"
					+ " says neither of which table, view or cursor, nor which cursors a package has, and the package has"
					+ " no table or view of the same columns, of the same precision, scale and length, that this user can"
					+ " see, so the driver cannot bind it: declare a RECORD type in the package's spec, with the same"
					+ " fields, or an OBJECT type, and use it for this parameter";
		}

		/** PL/SQL's {@code BOOLEAN}, as {@link OracleScalar} tells it, the one test of the library (#457). */
		public boolean isBoolean() {
			return OracleScalar.isBoolean(dataType);
		}

		/** Oracle's JSON type, from 21c on, which a value crosses as its JSON text. */
		public boolean isJson() {
			return "JSON".equals(dataType);
		}

		public boolean isIn() {
			return "IN".equals(inOut) || "IN/OUT".equals(inOut);
		}

		public boolean isOut() {
			return "OUT".equals(inOut) || "IN/OUT".equals(inOut);
		}

		/** The type may live in a schema other than the routine's. */
		public String ownerOr(String routineSchema) {
			return typeOwner != null ? typeOwner : routineSchema;
		}

		/**
		 * Whether a value declared with this Java type can go into this argument. It is only used to
		 * choose between versions of an overloaded routine; the database is still the one that really
		 * checks. An unknown Oracle type accepts, so that a version is not discarded for lack of
		 * knowledge on this side.
		 */
		boolean accepts(Class<?> javaType) {
			if (javaType == Object.class) {
				return true;
			}
			if (isStruct()) {
				return acceptsComposite(javaType);
			}
			if (isCollection()) {
				return Collection.class.isAssignableFrom(javaType)
						|| (javaType.isArray() && javaType != byte[].class);
			}
			if (isCursor()) {
				return List.class.isAssignableFrom(javaType);
			}
			if (dataType.contains("BOOLEAN")) {
				return javaType == boolean.class || javaType == Boolean.class;
			}
			if (isJson()) {
				return JsonCodec.accepts(javaType);
			}
			if (dataType.contains("CHAR") || dataType.endsWith("CLOB")) {
				// a PlsqlJson as its text, as JSON lives on 19c (#136)
				return CharSequence.class.isAssignableFrom(javaType) || javaType.isEnum()
						|| javaType == boolean.class || javaType == Boolean.class || javaType == PlsqlJson.class;
			}
			if (dataType.startsWith("TIMESTAMP") && dataType.contains(" WITH ")) {
				return javaType == java.time.OffsetDateTime.class || javaType == java.time.ZonedDateTime.class
						|| javaType == java.time.Instant.class;
			}
			if (dataType.equals("DATE") || dataType.startsWith("TIMESTAMP")) {
				return (Temporal.class.isAssignableFrom(javaType) || Date.class.isAssignableFrom(javaType))
						&& javaType != java.time.OffsetDateTime.class && javaType != java.time.ZonedDateTime.class
						&& javaType != java.time.Instant.class;
			}
			if (isNumeric()) {
				return Number.class.isAssignableFrom(javaType) || javaType == Boolean.class
						|| (javaType.isPrimitive() && javaType != char.class);
			}
			if (dataType.equals("RAW") || dataType.equals("LONG RAW") || dataType.equals("BLOB")) {
				return javaType == byte[].class;
			}
			if (isXmlType() && isJsonDocument(javaType)) {
				// a JSON document is no XML: its version, from 21c on, or none, rather than XMLTYPE's refusal (#437)
				return false;
			}
			return true;
		}

		/**
		 * Whether Penitent carries a value of this Oracle type, both ways: sends it, as an {@code IN}, and reads it, as
		 * an {@code OUT} or a return value. The others, such as a {@code BFILE} or an {@code XMLTYPE}, still
		 * {@linkplain #accepts accept} any Java type, but a version that fits only through one of them loses to a
		 * version that fits through a type Penitent carries (#281): {@code DBMS_LOB}'s versions for a {@code BFILE} are
		 * not the ones meant by a {@code String} or a {@code byte[]}. In the version chosen, they are refused before the
		 * call (#490).
		 */
		public boolean isCarried() {
			return isStruct() || isCollection() || isCursor() || isBoolean() || isJson() || isNumeric()
					|| CARRIED_SCALARS.contains(dataType);
		}

		/**
		 * The other scalar types Penitent carries, by their exact names: a type is not carried for looking like one that
		 * is, as a {@code BINARY_} one a future Oracle might add would look numeric, and pass for one (#490).
		 */
		private static final java.util.Set<String> CARRIED_SCALARS = java.util.Set.of("VARCHAR2", "VARCHAR", "CHAR",
				"NVARCHAR2", "NCHAR", "CLOB", "NCLOB", "LONG", "ROWID", "UROWID", "DATE", "TIMESTAMP",
				"TIMESTAMP WITH TIME ZONE", "TIMESTAMP WITH LOCAL TIME ZONE", "INTERVAL DAY TO SECOND",
				"INTERVAL YEAR TO MONTH", "RAW", "LONG RAW", "BLOB");

		/** A number, as {@link OracleScalar} tells it, the one test of the library (#457). */
		public boolean isNumeric() {
			return OracleScalar.isNumber(dataType);
		}

		/**
		 * How permissive this argument is for a Java parameter: lower is more restrictive, and among
		 * overloaded versions the most restrictive one wins. Only boolean has an ordering:
		 * {@code BOOLEAN} is exact, a number only takes 1 and 0, and a text accepts anything. The
		 * other pairs tie on purpose: for {@code NUMBER} versus {@code BINARY_INTEGER}, the version
		 * that runs is the one Oracle picks from the type sent, and here we could disagree with it.
		 *
		 * <p>With {@link PlsqlBoolean}, the parameter declared that it wants a literal, so
		 * {@code BOOLEAN} comes last, and the literals themselves say whether they are numbers or
		 * text.
		 *
		 * <p>A {@code PlsqlJson} is exactly Oracle's {@code JSON}, and fits a text after it (#136).
		 *
		 * <p>A type Penitent does not {@linkplain #isCarried carry} comes after all of them, whatever the Java type.
		 */
		int permissivenessFor(Parameter parameter, Class<?> javaType) {
			if (!isCarried()) {
				return NOT_CARRIED;
			}
			if (javaType == PlsqlJson.class) {
				return isJson() ? 0 : 1;
			}
			if (javaType != boolean.class && javaType != Boolean.class) {
				return 0;
			}
			PlsqlBoolean literals = parameter.getAnnotation(PlsqlBoolean.class);
			// literals left blank are the type's, as without the annotation (#197)
			if (literals != null && literals.trueValue().isBlank() && literals.falseValue().isBlank()) {
				literals = null;
			}
			if (literals == null) {
				return isBoolean() ? 0 : isNumeric() ? 1 : 2;
			}
			if (isBoolean()) {
				return 2;
			}
			// a literal left blank is the type's, so it fits a number as well as a text
			boolean numericLiterals = (literals.trueValue().isBlank() || isNumber(literals.trueValue()))
					&& (literals.falseValue().isBlank() || isNumber(literals.falseValue()));
			if (isNumeric()) {
				return numericLiterals ? 0 : 3;
			}
			return numericLiterals ? 1 : 0;
		}

		/** After the most permissive of the types Penitent carries, a text for a boolean literal of numbers. */
		private static final int NOT_CARRIED = 4;

		private static boolean isNumber(String text) {
			try {
				new BigDecimal(text);
				return true;
			} catch (NumberFormatException e) {
				return false;
			}
		}

		/**
		 * Whether {@code declared}, a {@code @PlsqlType} on the parameter, names this argument's type, as a block's
		 * names one (#285): a collection or a composite, by its name, its package's and its name, or with its owner
		 * too. A scalar has no name to give.
		 */
		boolean isNamed(String declared) {
			if (!isStruct() && !isCollection()) {
				return false;
			}
			String name = normalizeTypeName(declared);
			String simple = isStruct() ? compositeType(null).simpleName() : typeSubname != null ? typeSubname : typeName;
			String inPackage = typeSubname != null ? typeName + "." + typeSubname : typeName;
			return name.equals(simple) || name.equals(inPackage)
					|| typeOwner != null && name.equals(typeOwner + "." + inPackage);
		}

		/** With {@code @PlsqlType} on the parameter, which names the type: only the Java type's shape decides. */
		boolean acceptsNamed(Class<?> javaType) {
			return isStruct() ? javaType == Object.class || acceptsComposite(javaType, false) : accepts(javaType);
		}

		/** With {@code @PlsqlType}, the class says which type is its own; without it, only the shape decides. */
		private boolean acceptsComposite(Class<?> javaType) {
			return acceptsComposite(javaType, true);
		}

		private boolean acceptsComposite(Class<?> javaType, boolean byClass) {
			if (javaType.isPrimitive() || javaType.isEnum() || javaType.isArray()
					|| Number.class.isAssignableFrom(javaType) || CharSequence.class.isAssignableFrom(javaType)
					|| Boolean.class == javaType || Temporal.class.isAssignableFrom(javaType)
					|| Date.class.isAssignableFrom(javaType) || Collection.class.isAssignableFrom(javaType)
					|| Map.class.isAssignableFrom(javaType)) {
				return false;
			}
			PlsqlType declared = byClass ? javaType.getAnnotation(PlsqlType.class) : null;
			if (declared == null) {
				return true;
			}
			CompositeType type = compositeType(null);
			String declaredName = normalizeTypeName(declared.value());
			return declaredName.equals(type.simpleName()) || declaredName.equals(type.bindName());
		}

		@Override
		public String toString() {
			return name + " " + dataType + (typeName == null ? "" : "(" + typeName + ")");
		}
	}

	/**
	 * Where a routine is, after synonyms: its owner, its package, {@code null} outside one, and its name; and
	 * {@code via}, the synonym it was named through, quoted as a call names it, or {@code null} when none was; and
	 * {@code objectNumber}, the number of the package, or of the standalone routine, as {@code NAME_RESOLVE} gave it,
	 * or {@code null} for a name it did not resolve (#378).
	 */
	public record Target(String owner, String packageName, String routine, String via, Long objectNumber) {
	}

	/** Where {@code routineName}, of {@code packageName} or outside a package when it is {@code null}, is. */
	public static Target target(Dictionary dictionary, Names names, String schema, String packageName,
			String routineName) {
		boolean standalone = packageName == null;
		ObjectName resolved = resolve(dictionary, names, schema, standalone ? routineName : packageName, standalone);
		// outside a package, the synonym points to the routine itself, and it is the routine that gets the real name
		return standalone ? new Target(resolved.owner(), null, resolved.name(), resolved.via(), resolved.number())
				: new Target(resolved.owner(), resolved.name(), routineName, resolved.via(), resolved.number());
	}

	/** Reads the signature of one routine, and describes it for {@code method}: see {@link #of}. */
	public static RoutineMetadata read(Dictionary dictionary, Names names, String schema, String packageName,
			String routineName, Method method, PlsqlConverters converters, boolean byName) {
		return read(dictionary, target(dictionary, names, schema, packageName, routineName), method, converters,
				byName);
	}

	/**
	 * Reads the signature of the routine at {@code target}, resolved already, and describes it for {@code method}: a
	 * name that did not resolve is not resolved again on the way to its error (#75).
	 */
	public static RoutineMetadata read(Dictionary dictionary, Target target, Method method, PlsqlConverters converters,
			boolean byName) {
		RoutineSignatures signatures = dictionary.signatures(target.owner(), target.packageName(),
				List.of(target.routine()));
		return of(dictionary, target, signatures, method, converters, byName);
	}

	/**
	 * The routine at {@code target}, as {@code signatures} list it, in the version that fits {@code method}; or fails
	 * saying what exists.
	 *
	 * <p>A routine without arguments has no row in {@code ALL_ARGUMENTS}, so its existence is
	 * confirmed in {@code ALL_PROCEDURES}; otherwise a wrong name would pass as "a routine with zero
	 * arguments" and only blow up on the call.
	 */
	public static RoutineMetadata of(Dictionary dictionary, Target target, RoutineSignatures signatures,
			Method method, PlsqlConverters converters, boolean byName) {
		String routine = target.routine();
		java.util.Optional<RoutineSignatures.Listing> listing = signatures.of(routine);
		if (listing.isEmpty()) {
			requireRoutineExists(dictionary, new ObjectName(target.owner(), target.packageName()), routine,
					target.objectNumber() == null);
			RoutineMetadata empty = new RoutineMetadata(target.owner(), target.packageName(), routine, List.of(),
					false, target.via());
			return byName ? empty.boundByName(method) : empty;
		}
		List<RoutineMetadata> routines = new ArrayList<>(listing.get().versions().values().stream()
				.map(arguments -> new RoutineMetadata(target.owner(), target.packageName(), routine, arguments, false,
						target.via()))
				.toList());
		// a procedure without arguments does not show up in ALL_ARGUMENTS, not even as one version of an overload
		if (listing.get().counted() > routines.size()) {
			routines.add(new RoutineMetadata(target.owner(), target.packageName(), routine, List.of(), false,
					target.via()));
		}
		if (byName) {
			return chooseByName(routines, method, converters).requireNamedTypes(method);
		}
		RoutineMetadata chosen;
		try {
			chosen = routines.size() == 1 ? routines.get(0) : chooseVersion(routines, method, converters, false);
		} catch (PlsqlMappingException e) {
			String json = jsonNotTaken(routines, method, dictionary.database());
			if (json == null || !e.getMessage().startsWith("no version of")) {
				throw e;
			}
			throw new PlsqlMappingException(e.getMessage() + ". " + json, e);
		}
		return chosen.requireNamedTypes(method).requireNamedParams(method);
	}

	/**
	 * Why no version takes a JSON document of the method, a {@code Map}, a {@code List} or a {@code PlsqlJson}, when
	 * none takes it at its place, or {@code null}: it goes to Oracle's JSON type, which came with 21c, or as a
	 * {@code PlsqlJson} to a text. It went to an {@code XMLTYPE} version, as {@code DBMS_AQ.ENQUEUE}'s on 12.2, and was
	 * refused as XML (#437). A {@code List} that a version's collection takes is no JSON document there.
	 */
	private static String jsonNotTaken(List<RoutineMetadata> versions, Method method, int database) {
		Class<?>[] javaTypes = method.getParameterTypes();
		for (int i = 0; i < javaTypes.length; i++) {
			int position = i;
			Class<?> javaType = javaTypes[i];
			if (!Argument.isJsonDocument(javaType) || versions.stream().anyMatch(version ->
					position < version.parameters().size() && version.parameters().get(position).accepts(javaType))) {
				continue;
			}
			String name = versions.stream().filter(version -> position < version.parameters().size())
					.map(version -> version.parameters().get(position).name()).findFirst().orElse(javaNameOf(
							method.getParameters()[position]));
			return name + " is a " + javaType.getSimpleName() + ", a JSON document, which no version takes there: it"
					+ " goes to " + jsonType(database) + ", or, as a PlsqlJson, to a CLOB or a VARCHAR2 as its text";
		}
		return null;
	}

	/** Oracle's JSON type, from 21c on, said of {@code database}. */
	public static String jsonType(int database) {
		return !io.github.rponte.penitent.internal.dialect.OracleDialect.of(database).hasJsonType()
				? "Oracle's JSON type, and Oracle " + database + " has no JSON type, which came with 21c"
				: "a parameter of Oracle's JSON type";
	}

	/**
	 * With a single version, the error says which name did not match. With several, only those that
	 * match by name qualify, and the choice among them follows the same rule as binding by position.
	 */
	private static RoutineMetadata chooseByName(List<RoutineMetadata> versions, Method method,
			PlsqlConverters converters) {
		if (versions.size() == 1) {
			return versions.get(0).boundByName(method);
		}
		List<RoutineMetadata> bound = new ArrayList<>();
		List<String> refusals = new ArrayList<>();
		for (RoutineMetadata version : versions) {
			try {
				bound.add(version.boundByName(method));
			} catch (PlsqlMappingException e) {
				refusals.add(e.getMessage());
			}
		}
		if (bound.isEmpty()) {
			throw new PlsqlMappingException("no version of " + versions.get(0).qualifiedName()
					+ " matches by name: " + String.join("; ", new java.util.LinkedHashSet<>(refusals)));
		}
		return bound.size() == 1 ? bound.get(0) : chooseVersion(bound, method, converters, true);
	}

	/**
	 * This version with its parameters in the order of the Java method, found by name. From here on,
	 * {@link #parameters()} returns the Oracle parameter of each Java parameter, at the same position,
	 * and the rest of the library does not need to know how the binding was done.
	 */
	private RoutineMetadata boundByName(Method method) {
		List<Argument> params = parameters();
		Map<String, Argument> byOracleName = new LinkedHashMap<>();
		for (Argument param : params) {
			byOracleName.put(param.name(), param);
		}
		List<Argument> bound = new ArrayList<>();
		returnValue().ifPresent(bound::add);
		Map<String, String> javaNameOf = new LinkedHashMap<>();
		for (Parameter parameter : method.getParameters()) {
			String oracleName = oracleNameOf(method, parameter);
			String javaName = javaNameOf(parameter);
			Argument param = byOracleName.get(oracleName);
			if (param == null) {
				throw new PlsqlMappingException("parameter " + javaName + " looks for "
						+ oracleName + ", which " + qualifiedName() + " does not have. Parameters: " + params
						+ ". Use @PlsqlParam with the Oracle name.");
			}
			String other = javaNameOf.putIfAbsent(oracleName, javaName);
			if (other != null) {
				throw new PlsqlMappingException("parameters " + other + " and " + javaName
						+ " both map to " + oracleName + " of " + qualifiedName());
			}
			bound.add(param);
		}
		List<String> missing = params.stream()
				.filter(param -> !javaNameOf.containsKey(param.name()) && !param.defaulted())
				.map(Argument::name)
				.toList();
		if (!missing.isEmpty()) {
			throw new PlsqlMappingException(qualifiedName() + " requires " + missing
					+ ", which has no DEFAULT, and the method declares no parameter for it. Parameters: " + params);
		}
		return new RoutineMetadata(schema, packageName, routineName, bound, true, via);
	}

	/** The Oracle name: the one from {@link PlsqlParam}, or the Java name in SNAKE_CASE, like the method's. */
	/** The Oracle name a Java parameter binds to, by name: its {@code @PlsqlParam}, or its Java name in Oracle's style. */
	public static String oracleNameOf(Method method, Parameter parameter) {
		String name = BlockMetadata.nameOf(method, parameter);
		return parameter.isAnnotationPresent(PlsqlParam.class) ? normalize(name) : toRoutineName(name);
	}

	/** How to refer to the parameter in a message: by its Java name, which is what people search for in the code. */
	private static String javaNameOf(Parameter parameter) {
		PlsqlParam named = parameter.getAnnotation(PlsqlParam.class);
		if (parameter.isNamePresent()) {
			return parameter.getName();
		}
		return "@PlsqlParam(\"" + named.value() + "\")";
	}

	/**
	 * Chooses the version of an overloaded routine from the Java method's signature, which is what is
	 * known before there are values: the choice cannot depend on an argument being null. When in
	 * doubt it fails, instead of calling a version picked by luck.
	 */
	private static RoutineMetadata chooseVersion(List<RoutineMetadata> versions, Method method,
			PlsqlConverters converters, boolean byName) {
		List<RoutineMetadata> candidates = versions.stream().filter(version -> version.fits(method, converters))
				.toList();

		if (candidates.size() == 1) {
			return candidates.get(0);
		}
		List<RoutineMetadata> winners = candidates.stream()
				.filter(version -> candidates.stream()
						.allMatch(other -> other == version || version.isMoreRestrictiveThan(other, method, converters)))
				.toList();
		if (winners.size() == 1) {
			return winners.get(0);
		}
		String qualifiedName = versions.get(0).qualifiedName();
		String all = versions.stream().map(RoutineMetadata::signature).collect(Collectors.joining(", "));
		if (candidates.isEmpty()) {
			String named = java.util.Arrays.stream(method.getParameters())
					.filter(parameter -> parameter.isAnnotationPresent(PlsqlType.class))
					.map(parameter -> javaNameOf(parameter) + " @PlsqlType(\""
							+ parameter.getAnnotation(PlsqlType.class).value() + "\")")
					.collect(Collectors.joining(", "));
			throw new PlsqlMappingException("no version of " + qualifiedName + " matches the method"
					+ (named.isEmpty() ? "" : ", with " + named) + ": " + all);
		}
		throw new PlsqlMappingException("more than one version of " + qualifiedName + " matches the method: "
				+ candidates.stream().map(RoutineMetadata::signature).collect(Collectors.joining(", ")) + ". "
				+ wayOut(candidates, method.getParameterCount(), byName));
	}

	/**
	 * What tells the versions apart (#285): {@code @PlsqlType} on the parameter, when the arguments that differ are all
	 * composites or collections, which it names; binding by name, when the routine is bound by position and the
	 * versions name their parameters differently, as PL/SQL's named notation tells them apart (#159); a block, always.
	 */
	private static String wayOut(List<RoutineMetadata> candidates, int javaParameters, boolean byName) {
		boolean named = true;
		boolean namesDiffer = false;
		String example = null;
		for (int i = 0; i < javaParameters; i++) {
			int position = i;
			List<Argument> arguments = candidates.stream().map(version -> version.parameters().get(position)).toList();
			namesDiffer |= arguments.stream().map(Argument::name).distinct().count() > 1;
			boolean differ = arguments.stream().map(a -> java.util.Arrays.asList(a.dataType(), a.typeOwner(),
					a.typeName(), a.typeSubname())).distinct().count() > 1;
			if (!differ) {
				continue;
			}
			if (arguments.stream().allMatch(a -> a.isStruct() || a.isCollection())) {
				Argument first = arguments.get(0);
				example = example != null ? example
						: first.typeSubname() != null ? first.typeName() + "." + first.typeSubname() : first.typeName();
			} else {
				named = false;
			}
		}
		List<String> ways = new ArrayList<>();
		if (named && example != null) {
			ways.add("name its Oracle type with @PlsqlType on the parameter, as @PlsqlType(\"" + example + "\")");
		}
		if (!byName && namesDiffer) {
			ways.add("bind by name, with @PlsqlPackage(bind = PlsqlBind.BY_NAME) and @PlsqlParam where a Java name is"
					+ " not the Oracle one, since the versions name their parameters differently");
		}
		ways.add("call the desired version with @PlsqlBlock");
		String joined = ways.size() == 1 ? ways.get(0)
				: String.join(", ", ways.subList(0, ways.size() - 1)) + ", or " + ways.get(ways.size() - 1);
		return Character.toUpperCase(joined.charAt(0)) + joined.substring(1) + ".";
	}

	/**
	 * The same rule Java uses for overloaded methods: at least as restrictive as the other one in
	 * every parameter, and more restrictive in at least one. Without it, {@code f(BOOLEAN, VARCHAR2)}
	 * versus {@code f(VARCHAR2, BOOLEAN)} would have an arbitrary winner.
	 */
	private boolean isMoreRestrictiveThan(RoutineMetadata other, Method method, PlsqlConverters converters) {
		Parameter[] javaParameters = method.getParameters();
		boolean moreRestrictive = false;
		for (int i = 0; i < javaParameters.length; i++) {
			Class<?> sent = sentTypeOf(method, javaParameters[i], converters);
			int mine = parameters().get(i).permissivenessFor(javaParameters[i], sent);
			int theirs = other.parameters().get(i).permissivenessFor(javaParameters[i], sent);
			if (mine > theirs) {
				return false;
			}
			moreRestrictive |= mine < theirs;
		}
		return moreRestrictive;
	}

	/** Whether this version fits the method: kind of routine, number and types of parameters. */
	private boolean fits(Method method, PlsqlConverters converters) {
		if ((ReturnType.of(method) != void.class) != returnValue().isPresent()) {
			return false;
		}
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = parameters();
		if (javaParameters.length < requiredParameterCount() || javaParameters.length > params.size()) {
			return false;
		}
		for (int i = 0; i < javaParameters.length; i++) {
			Argument param = params.get(i);
			Parameter javaParameter = javaParameters[i];
			boolean holder = OutParameters.isDeclaredBy(javaParameter);
			if (holder != param.isOut()) {
				return false;
			}
			if (holder && OutParameters.valueClassOf(javaParameter) == null) {
				return false;
			}
			Class<?> sent = sentTypeOf(method, javaParameter, converters);
			PlsqlType named = javaParameter.getAnnotation(PlsqlType.class);
			if (named != null ? !param.isNamed(named.value()) || !param.acceptsNamed(sent) : !param.accepts(sent)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Fails if a parameter's {@code @PlsqlType} does not name its argument's type in the version chosen, as when the
	 * routine is not overloaded and there was nothing to choose (#285): the annotation says which type it is, and an
	 * annotation that says otherwise is a mistake, as the class's is.
	 */
	private RoutineMetadata requireNamedTypes(Method method) {
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = parameters();
		for (int i = 0; i < javaParameters.length && i < params.size(); i++) {
			PlsqlType named = javaParameters[i].getAnnotation(PlsqlType.class);
			if (named != null && !params.get(i).isNamed(named.value())) {
				throw new PlsqlMappingException("parameter " + javaNameOf(javaParameters[i]) + " declares @PlsqlType(\""
						+ named.value() + "\"), but " + params.get(i) + " of " + qualifiedName() + " is not of that type"
						+ (params.get(i).isStruct() || params.get(i).isCollection() ? ""
								: ": @PlsqlType names a composite or a collection, not a scalar"));
			}
		}
		return this;
	}

	/**
	 * Fails if a parameter's {@code @PlsqlParam} does not name the parameter at its position in the version chosen, bound
	 * by position (#292): there the annotation does not bind, and one that names another parameter, or one renamed
	 * since, is a mistake that would otherwise pass without a word. Binding by name, it is what binds.
	 */
	private RoutineMetadata requireNamedParams(Method method) {
		Parameter[] javaParameters = method.getParameters();
		List<Argument> params = parameters();
		for (int i = 0; i < javaParameters.length && i < params.size(); i++) {
			PlsqlParam named = javaParameters[i].getAnnotation(PlsqlParam.class);
			if (named != null && !normalize(named.value()).equals(params.get(i).name())) {
				String parameter = javaParameters[i].isNamePresent() ? javaParameters[i].getName() : "#" + (i + 1);
				throw new PlsqlMappingException("parameter " + parameter + " declares @PlsqlParam(\"" + named.value()
						+ "\"), but the parameter at its position in " + qualifiedName() + " is " + params.get(i)
						+ ". Bound by position, @PlsqlParam binds nothing and must name that parameter: fix the name,"
						+ " or bind by name, with bind = PlsqlBind.BY_NAME on its @PlsqlPackage or @PlsqlSchema.");
			}
		}
		return this;
	}

	/** The type that actually goes to the database: the {@code D} of the parameter's converter, if there is a scalar one. */
	static Class<?> sentTypeOf(Method method, Parameter parameter, PlsqlConverters converters) {
		Class<?> declared = declaredTypeOf(parameter);
		AppliedConverter applied = converterOf(method, parameter, converters);
		return applied == null || applied.elementWise() ? declared : applied.databaseType();
	}

	private static Class<?> declaredTypeOf(Parameter parameter) {
		return OutParameters.isDeclaredBy(parameter) ? OutParameters.valueClassOf(parameter) : parameter.getType();
	}

	public static AppliedConverter converterOf(Method method, Parameter parameter, PlsqlConverters converters) {
		boolean holder = OutParameters.isDeclaredBy(parameter);
		java.lang.reflect.Type generic = holder ? OutParameters.valueTypeOf(parameter) : parameter.getParameterizedType();
		requireNotOfNested(converters, parameter.getAnnotation(PlsqlConvert.class), generic,
				"parameter " + parameter.getName());
		return ConverterLookup.find(converters, parameter.getAnnotation(PlsqlConvert.class),
				declaredTypeOf(parameter), elementOrValueClassOf(generic), "parameter " + parameter.getName());
	}

	/** A converter of the innermost elements of a collection of collections is refused, with the way out (#612). */
	public static void requireNotOfNested(PlsqlConverters converters, PlsqlConvert annotation,
			java.lang.reflect.Type declared, String where) {
		String refusal = ConverterLookup.nestedRefusal(converters, annotation, declared);
		if (refusal != null) {
			throw new PlsqlMappingException(where + ": " + refusal);
		}
	}

	public static AppliedConverter converterOfReturn(Method method, PlsqlConverters converters) {
		requireNotOfNested(converters, method.getAnnotation(PlsqlConvert.class), ReturnType.genericOf(method),
				"the return value");
		return ConverterLookup.find(converters, method.getAnnotation(PlsqlConvert.class),
				ReturnType.of(method), elementOrValueClassOf(ReturnType.genericOf(method)), "the return value");
	}

	/** A package or, outside a package, a standalone routine: the object a synonym can point to. */
	/**
	 * Where a proxy's names were found, so that its methods do not each ask again (#169): the session's
	 * {@code current_schema}, and each package or standalone routine, through its synonyms. One per proxy, as its
	 * other caches: the first method described resolves the name, and the others use it, so that a proxy's methods
	 * never resolve the same name to two places, whichever session described each. A name that was not found is not
	 * kept, since it may be created later, and a call that fails as if the routine had changed clears them (#165).
	 */
	public static final class Names {

		private record Key(String schema, String name, boolean standalone) {
		}

		private volatile String currentSchema;
		private final ConcurrentMap<Key, ObjectName> found = new ConcurrentHashMap<>();
		/** The names Oracle resolved to an object of another database, by the link it named (#75). */
		private final ConcurrentMap<Key, Dictionary.Resolution> remote = new ConcurrentHashMap<>();

		String currentSchema(Dictionary dictionary) {
			String schema = currentSchema;
			if (schema == null) {
				schema = dictionary.currentSchema();
				currentSchema = schema;
			}
			return schema;
		}

		/** Forgets them all: the next describe resolves the names again. */
		public void clear() {
			currentSchema = null;
			found.clear();
			remote.clear();
		}
	}

	/**
	 * An object's real owner and name, {@code via}, the synonym it was named through, or {@code null}, and its number,
	 * or {@code null} when it is not known.
	 */
	private record ObjectName(String owner, String name, String via, Long number) {

		ObjectName(String owner, String name) {
			this(owner, name, null, null);
		}
	}

	/**
	 * Where the package, or the standalone routine, actually is: see {@link #resolveAll}. A name not found resolves to
	 * itself, in the schema, so that the error names it there.
	 */
	private static ObjectName resolve(Dictionary dictionary, Names names, String schema, String objectName,
			boolean standalone) {
		String what = standalone ? "standalone routine " : "package ";
		if (objectName.indexOf('@') >= 0) {
			// quoted as one name, it would not be found, as if it were not there (#75)
			throw new PlsqlMappingException(what + objectName + " names a database link, which Penitent does not"
					+ " follow" + Dictionary.THROUGH_A_LINK_WAY_OUT);
		}
		ObjectName found = resolveAll(dictionary, names, schema, List.of(objectName), standalone).get(objectName);
		if (found == null) {
			Dictionary.Resolution remote = names.remote.get(new Names.Key(schema, objectName, standalone));
			if (remote != null) {
				throw new PlsqlMappingException(Dictionary.throughALink(what + objectName, remote)
						+ Dictionary.THROUGH_A_LINK_WAY_OUT);
			}
			// a synonym of a link Oracle did not reach, or of anything not there, resolves as a name that does not
			// exist: where the synonym leads says more, unless the application chose to fail fast (#394)
			dictionary.synonymBehind(schema != null ? schema : names.currentSchema(dictionary), objectName,
					schema == null).ifPresent(synonym -> {
						throw new PlsqlMappingException(synonym instanceof Dictionary.Remote unreached
								? Dictionary.throughALink(what + objectName, unreached)
										+ Dictionary.THROUGH_A_LINK_WAY_OUT
								: Dictionary.broken(what + objectName, synonym,
										standalone ? "a function or a procedure" : "a package"));
					});
		}
		return found != null ? found : new ObjectName(schema != null ? schema : names.currentSchema(dictionary),
				objectName);
	}

	/**
	 * Where each standalone routine of {@code routineNames} is, after synonyms: only those found, by the name the
	 * method declares (#169).
	 */
	public static Map<String, Target> targets(Dictionary dictionary, Names names, String schema,
			java.util.Collection<String> routineNames) {
		Map<String, Target> targets = new LinkedHashMap<>();
		resolveAll(dictionary, names, schema, routineNames, true)
				.forEach((routine, at) -> targets.put(routine,
						new Target(at.owner(), null, at.name(), at.via(), at.number())));
		return targets;
	}

	/**
	 * Where each of {@code objectNames} actually is, as Oracle resolves it: an object in the schema itself takes
	 * precedence, then a private synonym and, without an explicit schema, a public one, through synonyms of synonyms.
	 * This has to be done here because {@code ALL_ARGUMENTS} only knows the real name. Only the names found are
	 * returned, and kept in {@code names}.
	 *
	 * <p>Oracle resolves them itself, with {@code DBMS_UTILITY.NAME_RESOLVE}, all of them in one round trip, up to
	 * {@value #NAMES_PER_RESOLVE} at a time (#174): the order is Oracle's by definition, not this library's rendering
	 * of it. It replaced rounds of {@code ALL_OBJECTS} and {@code ALL_SYNONYMS}, a query per owner each, and
	 * {@code ALL_SYNONYMS} costs about 50 ms a query on 21c. A name does not resolve when Oracle says it does not exist
	 * or is not accessible ({@code ORA-06564}), it is a cycle of synonyms ({@code ORA-00980}) or not something PL/SQL
	 * calls ({@code ORA-04047}), it is remote, or it is not of the kind asked for: a package for a standalone routine,
	 * or the other way round. {@link Dictionary#resolve} raises any other error, as a failure reading the dictionary.
	 */
	private static Map<String, ObjectName> resolveAll(Dictionary dictionary, Names names, String schema,
			java.util.Collection<String> objectNames, boolean standalone) {
		Map<String, ObjectName> found = new LinkedHashMap<>();
		List<String> pending = new ArrayList<>();
		for (String objectName : new java.util.LinkedHashSet<>(objectNames)) {
			ObjectName known = names.found.get(new Names.Key(schema, objectName, standalone));
			if (known != null) {
				found.put(objectName, known);
			} else {
				pending.add(objectName);
			}
		}
		for (int from = 0; from < pending.size(); from += NAMES_PER_RESOLVE) {
			List<String> chunk = pending.subList(from, Math.min(pending.size(), from + NAMES_PER_RESOLVE));
			// quoted, so that Oracle takes each name as the library normalized it, and the schema too when declared
			List<String> quoted = chunk.stream()
					.map(n -> schema != null ? quote(schema) + "." + quote(n) : quote(n)).toList();
			Dictionary.Resolutions resolutions = dictionary.resolve(quoted);
			names.currentSchema = resolutions.currentSchema();
			// in the schema declared, or else in the one the session resolved it in: another owner or another name is
			// a synonym's target, and the call goes through the synonym, as the interface named it
			String in = schema != null ? schema : resolutions.currentSchema();
			for (int k = 0; k < chunk.size(); k++) {
				Dictionary.Resolution resolution = resolutions.each().get(k);
				Names.Key key = new Names.Key(schema, chunk.get(k), standalone);
				if (resolution.resolved() && resolution.dblink() != null) {
					names.remote.put(key, resolution);
				} else {
					names.remote.remove(key);
				}
				ObjectName at = resolved(resolution, standalone);
				if (at != null && !(at.owner().equals(in) && at.name().equals(chunk.get(k)))) {
					at = new ObjectName(at.owner(), at.name(), quoted.get(k), at.number());
				}
				if (at != null) {
					found.put(chunk.get(k), at);
					names.found.put(new Names.Key(schema, chunk.get(k), standalone), at);
				}
			}
		}
		return found;
	}

	/** How many names one call of {@code NAME_RESOLVE}'s block takes: 9 binds each. */
	private static final int NAMES_PER_RESOLVE = 50;

	/** The object {@code resolution} names, if it is of the kind asked for; or {@code null}. */
	private static ObjectName resolved(Dictionary.Resolution resolution, boolean standalone) {
		if (!resolution.resolved() || resolution.dblink() != null) {
			return null;
		}
		boolean routine = (resolution.type() == PROCEDURE || resolution.type() == FUNCTION) && resolution.part1() == null;
		boolean pkg = resolution.type() == PACKAGE && resolution.part2() == null;
		if (standalone && routine) {
			return new ObjectName(resolution.schema(), resolution.part2(), null, resolution.objectNumber());
		}
		return !standalone && pkg
				? new ObjectName(resolution.schema(), resolution.part1(), null, resolution.objectNumber())
				: null;
	}

	/** {@code NAME_RESOLVE}'s {@code part1_type}: a standalone procedure, a standalone function, a package. */
	private static final int PROCEDURE = 7;
	private static final int FUNCTION = 8;
	private static final int PACKAGE = 9;

	private static String quote(String identifier) {
		return '"' + identifier + '"';
	}

	/**
	 * Fails if {@code name} is there, but INVALID (#184, A2): one that failed to compile has no rows in
	 * {@code ALL_ARGUMENTS} nor in {@code ALL_PROCEDURES}, and keeps none once what it needs is back, until it
	 * compiles; but a proxy that cannot read it does not call it, so Oracle never compiles it. Penitent does not compile
	 * it either, since it does not change the database: it says so, and how.
	 */
	private static void requireCompiled(Dictionary dictionary, String what, String owner, String name,
			String... types) {
		dictionary.statusOf(owner, name, types).filter(Dictionary.ObjectStatus::isInvalid).ifPresent(status -> {
			throw new PlsqlMappingException(what + " " + owner + "." + name + " is INVALID, and what it takes and"
					+ " returns cannot be read until it compiles: compile it, as ALTER " + status.type() + " " + owner
					+ "." + name + " COMPILE, or have each migration compile what it left invalid, as"
					+ " DBMS_UTILITY.COMPILE_SCHEMA does; its errors, if any, are in ALL_ERRORS");
		});
	}

	/** {@code unresolved}: the name did not resolve, so its error may be a synonym's, which a hint says (#394). */
	private static void requireRoutineExists(Dictionary dictionary, ObjectName target, String routineName,
			boolean unresolved) {
		String hint = unresolved ? dictionary.unresolvedHint() : "";
		String owner = target.owner();
		String packageName = target.name();
		if (dictionary.versionsOf(owner, packageName, routineName) > 0) {
			return;
		}
		if (packageName == null) {
			requireCompiled(dictionary, "standalone routine", owner, routineName, "FUNCTION", "PROCEDURE");
			throw new PlsqlMappingException("standalone routine " + owner + "." + routineName
					+ " does not exist or is not visible to this user (@PlsqlSchema maps the functions and"
					+ " procedures outside a package)" + hint);
		}
		List<String> available = dictionary.routinesOf(owner, packageName);

		if (available.isEmpty()) {
			requireCompiled(dictionary, "package", owner, packageName, "PACKAGE");
			throw new PlsqlMappingException("package " + owner + "." + packageName
					+ " does not exist or is not visible to this user" + hint);
		}
		throw new PlsqlMappingException("routine " + owner + "." + packageName + "." + routineName
				+ " does not exist. Available: " + String.join(", ", available));
	}

	/** This version as a message shows it: {@code (P_VALUE NUMBER) RETURN VARCHAR2}, or without RETURN for a procedure. */
	private String signature() {
		String parameters = parameters().stream().map(Argument::toString).collect(Collectors.joining(", ", "(", ")"));
		return returnValue().map(value -> parameters + " RETURN " + value.dataType()).orElse(parameters);
	}

	/**
	 * The return value, when it is a function. Asked several times on every call: a loop, where a stream built its
	 * pipeline each time (#577).
	 */
	public java.util.Optional<Argument> returnValue() {
		for (Argument argument : arguments) {
			if (argument.isReturnValue()) {
				return java.util.Optional.of(argument);
			}
		}
		return java.util.Optional.empty();
	}

	/**
	 * The formal parameters, in the order Java binds to them: the routine's or, with
	 * {@link PlsqlBind#BY_NAME}, the method's.
	 */
	public List<Argument> parameters() {
		// asked several times on every call: the arguments themselves, or but the return value the dictionary puts
		// first, at position 0, with nothing copied; a stream built its pipeline and a list each time (#577)
		int returns = 0;
		for (Argument argument : arguments) {
			if (argument.isReturnValue()) {
				returns++;
			}
		}
		if (returns == 0) {
			return arguments;
		}
		if (returns == 1 && arguments.get(0).isReturnValue()) {
			return arguments.subList(1, arguments.size());
		}
		return arguments.stream().filter(a -> !a.isReturnValue()).toList();
	}

	/** How many parameters are required: all but those with DEFAULT at the end of the list. */
	int requiredParameterCount() {
		List<Argument> params = parameters();
		int required = params.size();
		while (required > 0 && params.get(required - 1).defaulted()) {
			required--;
		}
		return required;
	}

	/** For messages and the log: the names as the dictionary spells them, without quotes. */
	public String qualifiedName() {
		return schema + "." + (packageName == null ? "" : packageName + ".") + routineName;
	}

	/** For the call: a name created in quotes, such as {@code "fixtureLowercase"}, only matches in quotes. */
	private String callName() {
		if (via != null) {
			return packageName == null ? via : via + "." + quoted(routineName);
		}
		return quoted(schema) + "." + (packageName == null ? "" : quoted(packageName) + ".") + quoted(routineName);
	}

	/**
	 * When the synonym this routine is called through points elsewhere than it did for {@code before}, which says so:
	 * {@code SVC now points to APP.SVC_GREEN, not APP.SVC_BLUE}; empty otherwise.
	 */
	public java.util.Optional<String> repointedFrom(RoutineMetadata before) {
		String now = schema + "." + (packageName != null ? packageName : routineName);
		String then = before.schema() + "." + (before.packageName() != null ? before.packageName() : before.routineName());
		if (via == null || !via.equals(before.via()) || now.equals(then)) {
			return java.util.Optional.empty();
		}
		return java.util.Optional.of(via.replace("\"", "") + " now points to " + now + ", not " + then);
	}

	/**
	 * {@code {call PKG.ROUTINE(P_A => ?, P_B => ?)}} for a procedure, {@code {? = call PKG.FUNC(P_A => ?)}} for a
	 * function, without the package for a standalone routine, with as many arguments as the caller supplied, not as
	 * many as the routine declares: Oracle fills in a parameter left out with its DEFAULT.
	 *
	 * <p><b>Always in named notation (#159).</b> Binding by name, the parameters are in the Java order, each found by
	 * its name. Binding by position, they are the routine's first ones as this description read them, so each value
	 * goes to the parameter that was at its position when the proxy checked the method, by that parameter's name. A
	 * call by position, {@code F(?, ?)}, matched the order of the routine at each execution instead: after a deploy
	 * that inserts a parameter with DEFAULT in the middle, or swaps two of the same type, it sent the values to other
	 * parameters with no error, and a renamed parameter took the value meant for the old one. In named notation those
	 * get the values the method was written for, or fail without running, after which the routine is described again.
	 * Measured on 23ai, 21c and 19c: where a call by position works, a named one gives the same result, overloads
	 * and parameters left out at the end included.
	 *
	 * <p>An argument of a type that the driver does not know takes the placeholder and the return value of its
	 * {@link Carrier}, such as {@code JSON(?)} and {@code JSON_SERIALIZE(... RETURNING CLOB)} for Oracle's JSON type
	 * with driver 19: the database converts the value, and the driver sees only a type it knows. One that needs a
	 * variable between the routine and the bind, a {@link BlockCarrier}, puts the call inside an anonymous block.
	 */
	public StatementLayout statementLayout(int providedArgumentCount, boolean expectsResult, Carriers carriers) {
		List<Argument> given = parameters().subList(0, providedArgumentCount);
		boolean inBlock = given.stream().anyMatch(p -> carriers.of(p).orElse(null) instanceof BlockCarrier)
				|| expectsResult && returnValue().flatMap(carriers::of).orElse(null) instanceof BlockCarrier;
		if (inBlock) {
			return blockLayout(given, expectsResult, carriers);
		}
		// one placeholder per argument, after the return value's: an IN OUT is bound and read at the same one
		int offset = expectsResult ? 1 : 0;
		List<StatementLayout.Positions> slots = new java.util.ArrayList<>(providedArgumentCount);
		for (int i = 0; i < providedArgumentCount; i++) {
			Argument parameter = parameters().get(i);
			int position = i + 1 + offset;
			slots.add(new StatementLayout.Positions(parameter.isIn() ? position : StatementLayout.Positions.NONE,
					parameter.isOut() ? position : StatementLayout.Positions.NONE));
		}
		return new StatementLayout(callStatement(providedArgumentCount, expectsResult, carriers),
				expectsResult ? 1 : StatementLayout.Positions.NONE, slots);
	}

	/**
	 * The call inside an anonymous block, when a {@link BlockCarrier} needs a variable between the routine and its bind
	 * (#138). Its binds, in the order the block has them: each carried input, set before the call; the return value,
	 * when it is not carried; the arguments, in named notation as the direct call's, a carried one passing its
	 * variable; the carried outputs, after the call. For a function returning a {@code BOOLEAN}, an {@code OUT} and an
	 * {@code IN OUT} of it, before 23ai with driver 23:
	 *
	 * <pre>{@code
	 * DECLARE penitent_2 BOOLEAN; penitent_3 BOOLEAN; penitent_r BOOLEAN;
	 * BEGIN penitent_3 := (? = 1);
	 * penitent_r := PKG.F(P_A => ?, P_O => penitent_2, P_IO => penitent_3);
	 * ? := CASE WHEN penitent_r THEN 1 WHEN NOT penitent_r THEN 0 END;
	 * ? := CASE WHEN penitent_2 THEN 1 WHEN NOT penitent_2 THEN 0 END;
	 * ? := CASE WHEN penitent_3 THEN 1 WHEN NOT penitent_3 THEN 0 END; END;
	 * }</pre>
	 *
	 * For Oracle's JSON type with driver 19 (#238), an {@code OUT} and an {@code IN OUT} take a {@code JSON} variable,
	 * and the return value and an {@code IN} keep the conversions of a direct call:
	 *
	 * <pre>{@code
	 * DECLARE penitent_2 JSON;
	 * BEGIN penitent_2 := JSON(?);
	 * ? := JSON_SERIALIZE(PKG.F(P_IN => JSON(?), P_IO => penitent_2) RETURNING CLOB);
	 * ? := JSON_SERIALIZE(penitent_2 RETURNING CLOB); END;
	 * }</pre>
	 *
	 * If the routine raises, no output is assigned, as with the direct call.
	 */
	private StatementLayout blockLayout(List<Argument> given, boolean expectsResult, Carriers carriers) {
		List<String> declarations = new java.util.ArrayList<>();
		List<String> before = new java.util.ArrayList<>();
		List<String> after = new java.util.ArrayList<>();
		int position = 0;
		int[] in = new int[given.size()];
		int[] out = new int[given.size()];

		for (int i = 0; i < given.size(); i++) {
			if (carriers.of(given.get(i)).orElse(null) instanceof BlockCarrier carrier) {
				declarations.addAll(carrier.declarations(variable(i)));
				if (given.get(i).isIn()) {
					before.add(carrier.input(variable(i)));
					in[i] = ++position;
					position += carrier.binds() - 1;
				}
			}
		}
		int result = StatementLayout.Positions.NONE;
		BlockCarrier returned = null;
		String assignment = "";
		String[] around = { "", "" };
		if (expectsResult) {
			java.util.Optional<Carrier> carrier = returnValue().flatMap(carriers::of);
			if (carrier.orElse(null) instanceof BlockCarrier block) {
				returned = block;
				declarations.addAll(block.declarations("penitent_r"));
				assignment = "penitent_r := ";
			} else {
				// a carrier that needs no variable converts the return value around the call, as in a direct one (#238)
				assignment = "? := ";
				result = ++position;
				if (carrier.isPresent()) {
					around = around(carrier.get());
				}
			}
		}
		List<CallStatement.Argument> arguments = new java.util.ArrayList<>(given.size());
		for (int i = 0; i < given.size(); i++) {
			Argument parameter = given.get(i);
			java.util.Optional<Carrier> carrier = carriers.of(parameter);
			if (carrier.orElse(null) instanceof BlockCarrier) {
				arguments.add(new CallStatement.Argument(quoted(parameter.name()), variable(i)));
			} else {
				arguments.add(new CallStatement.Argument(quoted(parameter.name()),
						carrier.map(Carrier::placeholder).orElse("?")));
				int at = ++position;
				in[i] = parameter.isIn() ? at : StatementLayout.Positions.NONE;
				out[i] = parameter.isOut() ? at : StatementLayout.Positions.NONE;
			}
		}
		if (returned != null) {
			after.add(returned.output("penitent_r"));
			result = ++position;
			position += returned.binds() - 1;
		}
		for (int i = 0; i < given.size(); i++) {
			if (carriers.of(given.get(i)).orElse(null) instanceof BlockCarrier carrier && given.get(i).isOut()) {
				after.add(carrier.output(variable(i)));
				out[i] = ++position;
				position += carrier.binds() - 1;
			}
		}
		List<StatementLayout.Positions> slots = new java.util.ArrayList<>(given.size());
		for (int i = 0; i < given.size(); i++) {
			slots.add(new StatementLayout.Positions(in[i], out[i]));
		}
		return new StatementLayout(CallStatement.block(declarations, before, assignment, around[0], callName(), arguments,
				around[1], after), result, slots);
	}

	/**
	 * The block's variable for the argument at {@code index}, counted from 0, as {@code penitent_2}; the return value's is
	 * {@code penitent_r}. The prefix is long on purpose. In a block, a local variable takes precedence over a schema's or
	 * a package's name: one named {@code r} or {@code p_1} would capture the first part of a call such as
	 * {@code P_1.PKG.F(...)}, and the block would not compile. A prefix of the library's own makes that collision as good
	 * as impossible, and tells whoever reads the SQL, in the call log, {@code V$SQL} or an AWR report, that the library
	 * wrote it. What it costs is measured: about 90 bytes more than one-letter names in a block of three BOOLEANs, sent
	 * when the statement is prepared, against a round trip; Oracle keeps one cursor per text, not per call.
	 */
	private static String variable(int index) {
		return "penitent_" + (index + 1);
	}

	private CallStatement callStatement(int providedArgumentCount, boolean expectsResult, Carriers carriers) {
		List<Argument> params = parameters();
		List<CallStatement.Argument> arguments = new java.util.ArrayList<>(providedArgumentCount);
		for (int i = 0; i < providedArgumentCount; i++) {
			arguments.add(new CallStatement.Argument(quoted(params.get(i).name()),
					carriers.of(params.get(i)).map(Carrier::placeholder).orElse("?")));
		}
		String[] around = expectsResult ? returnValue().flatMap(carriers::of).map(RoutineMetadata::around)
				.orElse(new String[] { "", "" }) : new String[] { "", "" };
		return CallStatement.call(expectsResult, callName(), arguments, around[0], around[1]);
	}

	/**
	 * What a carrier's conversion of the return value puts before the call and after it, as {@code JSON_SERIALIZE(}
	 * and {@code  RETURNING CLOB)}.
	 */
	private static String[] around(Carrier carrier) {
		String wrapped = carrier.result(CALL);
		return new String[] { wrapped.substring(0, wrapped.indexOf(CALL)),
				wrapped.substring(wrapped.indexOf(CALL) + CALL.length()) };
	}

	/** Where a carrier's conversion of the return value puts the call, to find what goes around it. */
	private static final String CALL = "<call>";

	/** A name Oracle stores as written without quotes: upper case, from a letter. */
	private static final java.util.regex.Pattern UNQUOTED = java.util.regex.Pattern.compile("[A-Z][A-Z0-9_$#]*");

	/** A name created in quotes, such as {@code "pValue"}, only matches in quotes. */
	private static String quoted(String name) {
		return UNQUOTED.matcher(name).matches() ? name : "\"" + name.replace("\"", "\"\"") + "\"";
	}

	/**
	 * The element type of a collection, read from the dictionary; {@code null} when the element is a
	 * scalar.
	 *
	 * <p>The dictionary knows this without help, and knows it for all four forms: a schema-level
	 * collection in {@code ALL_COLL_TYPES}, a package collection in {@code ALL_PLSQL_COLL_TYPES},
	 * each with a composite or scalar element. For {@code TABLE OF <table>%ROWTYPE}, the
	 * {@code elem_type_name} itself already comes with the literal suffix, which is exactly the name
	 * {@code createStruct} accepts.
	 */
	static CompositeType elementTypeOf(TypeDescriptions types, Dictionary dictionary, Argument collection, String schema) {
		return collectionTypeOf(types, dictionary, collection, schema).compositeElement();
	}

	/** The collection of an argument, with what it holds, read from the dictionary. */
	public static CollectionType collectionTypeOf(TypeDescriptions types, Dictionary dictionary, Argument collection, String schema) {
		if (!collection.isCollection()) {
			throw new PlsqlMappingException(collection.name() + " is " + collection.dataType()
					+ ", not a collection");
		}
		String owner = collection.ownerOr(schema);
		return collection.typeSubname() != null
				? collectionTypeOf(types, dictionary, owner, collection.typeName(), collection.typeSubname())
				: collectionTypeOf(types, dictionary, owner, null, collection.typeName());
	}

	/** The index type of a collection, such as {@code PLS_INTEGER}, or {@code null} if it is not {@code INDEX BY}. */
	public static String indexByOf(TypeDescriptions types, Dictionary dictionary, String schema, String container, String typeName) {
		return types.collection(new TypeDescription.TypeName(schema, container, typeName), dictionary).indexBy();
	}

	public static String elementTypeNameOf(TypeDescriptions types, Dictionary dictionary, Argument collection,
			String schema) {
		String owner = collection.ownerOr(schema);
		return collection.typeSubname() != null
				? elementTypeNameOf(types, dictionary, owner, collection.typeName(), collection.typeSubname())
				: elementTypeNameOf(types, dictionary, owner, null, collection.typeName());
	}

	/** The name as the dictionary spells it, including for a scalar element: {@code TIMESTAMP(6) WITH TIME ZONE}. */
	private static String elementTypeNameOf(TypeDescriptions types, Dictionary dictionary, String schema, String container, String typeName) {
		return types.collection(new TypeDescription.TypeName(schema, container, typeName), dictionary).elementTypeName();
	}

	/**
	 * The {@code T} of a {@code List<T>} or {@code T[]}, as {@link #elementClassOf}, or the {@code V} of a
	 * {@code Map<K, V>}, as an {@code INDEX BY}'s values are read with their keys (#227): a converter applies to those.
	 */
	public static Class<?> elementOrValueClassOf(java.lang.reflect.Type declared) {
		if (declared instanceof java.lang.reflect.ParameterizedType parameterized
				&& parameterized.getRawType() instanceof Class<?> raw && java.util.Map.class.isAssignableFrom(raw)
				&& parameterized.getActualTypeArguments().length == 2
				&& parameterized.getActualTypeArguments()[1] instanceof Class<?> value) {
			return value;
		}
		return elementClassOf(declared);
	}

	public static Class<?> elementClassOf(java.lang.reflect.Type declared) {
		if (declared instanceof Class<?> type) {
			return type.getComponentType();
		}
		if (declared instanceof java.lang.reflect.ParameterizedType parameterized
				&& parameterized.getActualTypeArguments().length == 1
				&& parameterized.getActualTypeArguments()[0] instanceof Class<?> element) {
			return element;
		}
		return null;
	}

	/**
	 * The same lookup as {@link #elementTypeOf(TypeDescriptions, Dictionary, Argument, String)}, addressed by name: it
	 * serves a collection that is an attribute of a composite type, not a routine parameter. A null
	 * {@code container} means a collection declared in the schema.
	 */
	static CompositeType elementTypeOf(TypeDescriptions types, Dictionary dictionary, String schema, String container, String typeName) {
		return collectionTypeOf(types, dictionary, schema, container, typeName).compositeElement();
	}

	/**
	 * The collection and, level by level, what it holds. An element that is itself a collection, as in
	 * {@code TABLE OF NAME_LIST_T}, has an owner like an OBJECT, so only the {@code typecode} tells them
	 * apart; treated as an OBJECT, it would be looked up for attributes it does not have.
	 */
	public static CollectionType collectionTypeOf(TypeDescriptions types, Dictionary dictionary, String schema, String container, String typeName) {
		TypeDescription.Collection described = types.collection(new TypeDescription.TypeName(schema, container,
				typeName), dictionary);
		java.util.Optional<Dictionary.Element> element = java.util.Optional.ofNullable(described.element());
		if (element.isPresent() && element.get().isRef()) {
			throw new PlsqlMappingException("collection " + (container == null ? typeName : container + "." + typeName)
					+ " holds REFs to " + element.get().name() + ", pointers to rows of an object table, which"
					+ " Penitent does not map: pass the objects themselves, or follow the REFs in PL/SQL");
		}
		if (element.isPresent() && element.get().isXmlType()) {
			throw new PlsqlMappingException("collection " + (container == null ? typeName : container + "." + typeName)
					+ " holds XMLTYPE, which Penitent does not carry yet: declare a collection of CLOB or VARCHAR2 in"
					+ " the application, filled with each document's text, as getClobVal() gives it");
		}
		if (element.isEmpty()) {
			throw new PlsqlMappingException("collection "
					+ (container == null ? typeName : container + "." + typeName) + " in " + schema
					+ " does not exist or is not visible to this user");
		}
		String bindName = CompositeType.qualified(schema, container, typeName);
		String elementOwner = element.get().owner();
		String elementContainer = element.get().packageName();
		String elementName = element.get().name();
		if (isCollection(types, dictionary, schema, elementOwner, elementContainer, elementName)) {
			return new CollectionType(bindName, collectionTypeOf(types, dictionary,
					elementOwner != null ? elementOwner : schema, elementContainer, elementName),
					described.elementTypeName(), described.indexBy(), container != null);
		}
		CompositeType composite = elementOf(schema, elementOwner, elementContainer, elementName);
		return new CollectionType(bindName, composite != null ? composite
				: new OracleScalar(elementName, null, element.get().precision(), element.get().scale(),
						element.get().length(), element.get().charUsed()),
				described.elementTypeName(), described.indexBy(), container != null);
	}

	private static boolean isCollection(TypeDescriptions types, Dictionary dictionary, String schema, String owner, String container,
			String name) {
		String typeOwner = owner != null ? owner : schema;
		if (container != null) {
			return types.typecode(new TypeDescription.TypeName(typeOwner, container, name), dictionary)
					.filter("COLLECTION"::equals).isPresent();
		}
		return owner != null && name != null && !name.endsWith("%ROWTYPE")
				&& types.typecode(new TypeDescription.TypeName(typeOwner, null, name), dictionary)
						.filter("COLLECTION"::equals).isPresent();
	}

	/** As {@link #elementTypeOf}, or the {@code V} of a {@code Map<K, V>}, an {@code INDEX BY} read with its keys (#227). */
	public static java.lang.reflect.Type elementOrValueTypeOf(java.lang.reflect.Type declared) {
		if (declared instanceof java.lang.reflect.ParameterizedType parameterized
				&& parameterized.getRawType() instanceof Class<?> raw && java.util.Map.class.isAssignableFrom(raw)
				&& parameterized.getActualTypeArguments().length == 2) {
			return parameterized.getActualTypeArguments()[1];
		}
		return elementTypeOf(declared);
	}

	/** The {@code T} of a {@code List<T>} or {@code T[]}, which may itself be generic, as in {@code List<List<String>>}. */
	public static java.lang.reflect.Type elementTypeOf(java.lang.reflect.Type declared) {
		if (declared instanceof Class<?> type) {
			return type.getComponentType();
		}
		if (declared instanceof java.lang.reflect.GenericArrayType array) {
			return array.getGenericComponentType();
		}
		if (declared instanceof java.lang.reflect.ParameterizedType parameterized
				&& parameterized.getActualTypeArguments().length == 1) {
			return parameterized.getActualTypeArguments()[0];
		}
		return null;
	}

	/** The same decision order as {@link Argument#compositeType}, applied to the element. */
	static CompositeType elementOf(String schema, String owner, String container, String name) {
		String elementOwner = owner != null ? owner : schema;
		if (container != null) {
			return new CompositeType(CompositeType.Kind.PLSQL_RECORD, elementOwner, container, name,
					container + "." + name);
		}
		if (name != null && name.endsWith("%ROWTYPE")) {
			return new CompositeType(CompositeType.Kind.ROWTYPE, elementOwner, null,
					name.substring(0, name.length() - "%ROWTYPE".length()), name);
		}
		if (owner != null) {
			return new CompositeType(CompositeType.Kind.OBJECT, owner, null, name, name);
		}
		return null; // scalar: VARCHAR2, NUMBER, DATE...
	}

	public static String toRoutineName(String javaMethodName) {
		StringBuilder sb = new StringBuilder();
		for (char c : javaMethodName.toCharArray()) {
			if (Character.isUpperCase(c) && !sb.isEmpty()) {
				sb.append('_');
			}
			sb.append(Character.toUpperCase(c));
		}
		return sb.toString();
	}

	/**
	 * An Oracle identifier written in an annotation, read the way SQL reads it: unquoted, it becomes upper
	 * case; in double quotes, it keeps its case, as in {@code "fixtureLowercase"}.
	 */
	public static String normalize(String identifier) {
		if (identifier == null) {
			return null;
		}
		if (identifier.length() >= 2 && identifier.startsWith("\"") && identifier.endsWith("\"")) {
			return identifier.substring(1, identifier.length() - 1).replace("\"\"", "\"");
		}
		return identifier.toUpperCase(Locale.ROOT);
	}

	/**
	 * The parts of a dotted name, such as {@code PACKAGE.RECORD}, each one normalized on its own: a dot
	 * inside quotes is part of the name.
	 */
	static List<String> normalizeParts(String qualified) {
		List<String> parts = new ArrayList<>();
		StringBuilder part = new StringBuilder();
		boolean quoted = false;
		for (char c : qualified.toCharArray()) {
			if (c == '"') {
				quoted = !quoted;
			}
			if (c == '.' && !quoted) {
				parts.add(normalize(part.toString()));
				part.setLength(0);
			} else {
				part.append(c);
			}
		}
		parts.add(normalize(part.toString()));
		return parts;
	}

	/**
	 * A type name as {@link PlsqlType} or {@link PlsqlBlock#resultType()} declares it, normalized part by
	 * part, and with the {@code %ROWTYPE} suffix, which is never quoted, in upper case.
	 */
	public static String normalizeTypeName(String declared) {
		String suffix = "";
		if (declared.toUpperCase(Locale.ROOT).endsWith("%ROWTYPE")) {
			suffix = "%ROWTYPE";
			declared = declared.substring(0, declared.length() - suffix.length());
		}
		return String.join(".", normalizeParts(declared)) + suffix;
	}
}
