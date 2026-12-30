package io.github.rponte.penitent.internal.metadata;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlParam;
import io.github.rponte.penitent.PlsqlTransient;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.CollectionType;
import io.github.rponte.penitent.internal.convert.CompositeType;
import io.github.rponte.penitent.internal.metadata.Dictionary.ObjectName;

/**
 * A {@link PlsqlBlock} block translated into what JDBC understands: text with {@code ?} and the order
 * in which the names appear.
 *
 * <p>Each <b>occurrence</b> of {@code :name} is a bind position, so a repeated name is bound more
 * than once. That is what JDBC requires, and it avoids the surprise of the second use coming in
 * empty.
 *
 * <p>{@code :result} is a cursor when {@code resultType} says {@code SYS_REFCURSOR} or, without
 * {@code resultType}, when the code opens it, with {@code OPEN :result FOR}. Any other
 * {@code resultType} is a composite or a collection, and the dictionary says which.
 *
 * <p>A {@link io.github.rponte.penitent.PlsqlOut} parameter is an output of the block too (#356), at the single position
 * of its placeholder, which the block uses once. It is a cursor when {@code @PlsqlType("SYS_REFCURSOR")} says so or
 * when the code opens it, with {@code OPEN :name FOR}: {@code cursorOutputs} holds those names.
 */
public record BlockMetadata(String sql, List<String> placeholders, String resultType, int resultPosition,
		boolean cursorResult, Set<String> cursorOutputs) {

	/** A letter or {@code _} after the colon: that is what tells {@code :name} apart from {@code :=}. */
	private static final Pattern PLACEHOLDER = Pattern.compile(":([A-Za-z_][A-Za-z0-9_]*)");

	/**
	 * What Oracle does not read as code, and where a {@code :} is not a placeholder: comments,
	 * alternative-quoting literals, ordinary literals and quoted identifiers.
	 */
	static final Pattern NOT_CODE = Pattern.compile(
			"--[^\\n]*+"
					+ "|/\\*.*?\\*/"
					+ "|(?<![A-Za-z0-9_$#])[nN]?[qQ]'(?:\\[.*?\\]|\\{.*?\\}|\\(.*?\\)|<.*?>|([^\\s\\[{(<]).*?\\1)'"
					+ "|'[^']*+(?:''[^']*+)*+'"
					+ "|\"[^\"]*+\"",
			Pattern.DOTALL);

	static final String RESULT = "result";

	static final String CURSOR = "SYS_REFCURSOR";

	/** The type name that makes a placeholder a cursor, as {@code @PlsqlType("SYS_REFCURSOR")}. */
	public static final String CURSOR_TYPE = CURSOR;

	/** Only in code: in a comment or a literal, it opens nothing. */
	private static final Pattern OPENS_RESULT = Pattern.compile("(?i)\\bopen\\s+:result\\s+for\\b");

	public static BlockMetadata of(Method method, PlsqlBlock block) {
		String text = block.value();
		StringBuilder sql = new StringBuilder();
		List<String> placeholders = new ArrayList<>();
		int end = 0;

		StringBuilder code = new StringBuilder();
		Matcher notCode = NOT_CODE.matcher(text);
		while (notCode.find()) {
			appendCode(text.substring(end, notCode.start()), sql, placeholders);
			code.append(text, end, notCode.start()).append(' ');
			sql.append(notCode.group());
			end = notCode.end();
		}
		appendCode(text.substring(end), sql, placeholders);
		code.append(text.substring(end));

		int resultPosition = -1;
		for (int i = 0; i < placeholders.size(); i++) {
			if (RESULT.equalsIgnoreCase(placeholders.get(i))) {
				if (resultPosition >= 0) {
					throw new PlsqlMappingException(
							"the block uses :result more than once; it is the only output and there can be only one");
				}
				resultPosition = i + 1;
			}
		}

		requireConsistentWithSignature(method, placeholders, resultPosition);
		requireNoReachIntoOutputs(method, text, resultPosition >= 0);
		requireNoWriteIntoInputs(method, text);
		boolean cursorResult = resultPosition >= 0 && (block.resultType().isBlank()
				? OPENS_RESULT.matcher(code).find()
				: CURSOR.equalsIgnoreCase(block.resultType().strip()));
		requireResultTypeToBeKnown(method, block, resultPosition, cursorResult);
		return new BlockMetadata(sql.toString(), List.copyOf(placeholders), block.resultType(), resultPosition,
				cursorResult, cursorOutputsOf(method, code));
	}

	/** The same block, with {@code :result} of the type named elsewhere, as on its class. */
	public BlockMetadata withResultType(String type) {
		return new BlockMetadata(sql, placeholders, type, resultPosition, cursorResult, cursorOutputs);
	}

	/** Whether the output named {@code name} is a cursor. */
	public boolean isCursorOutput(String name) {
		return cursorOutputs.contains(name);
	}

	/**
	 * The outputs that are cursors: named so by {@code @PlsqlType("SYS_REFCURSOR")}, or opened by the code, with
	 * {@code OPEN :name FOR}, which in a comment or a literal opens nothing, as for {@code :result}.
	 */
	private static Set<String> cursorOutputsOf(Method method, CharSequence code) {
		Set<String> cursors = new LinkedHashSet<>();
		for (Parameter parameter : method.getParameters()) {
			if (!OutParameters.isDeclaredBy(parameter) || isTransient(parameter)) {
				continue;
			}
			String name = nameOf(method, parameter);
			PlsqlType declared = parameter.getAnnotation(PlsqlType.class);
			boolean opened = Pattern.compile("(?i)\\bopen\\s+:" + Pattern.quote(name) + "\\s+for\\b").matcher(code)
					.find();
			if (declared != null ? CURSOR.equalsIgnoreCase(declared.value().strip()) : opened) {
				cursors.add(name);
			}
		}
		return Set.copyOf(cursors);
	}

	/**
	 * Without {@code resultType}, the type of {@code :result} comes from Java, and a {@code List} says
	 * neither which collection nor whether it is one: Oracle would answer {@code PLS-00382}. A cursor
	 * needs no name, but becomes a {@code List} and nothing else.
	 */
	private static void requireResultTypeToBeKnown(Method method, PlsqlBlock block, int resultPosition,
			boolean cursorResult) {
		if (resultPosition < 0) {
			return;
		}
		Class<?> returned = ReturnType.of(method);
		if (cursorResult && !List.class.isAssignableFrom(returned)) {
			throw new PlsqlMappingException(":result is a cursor; declare List<T>, not "
					+ returned.getSimpleName());
		}
		boolean many = java.util.Collection.class.isAssignableFrom(returned)
				|| (returned.isArray() && returned != byte[].class);
		if (many && !cursorResult && block.resultType().isBlank()) {
			throw new PlsqlMappingException(":result is a " + returned.getSimpleName()
					+ "; declare resultType with the collection type, as in resultType = \"NAME_LIST_T\", or open it"
					+ " as a cursor with OPEN :result FOR");
		}
	}

	private static void appendCode(String code, StringBuilder sql, List<String> placeholders) {
		Matcher matcher = PLACEHOLDER.matcher(code);
		int end = 0;
		while (matcher.find()) {
			sql.append(code, end, matcher.start()).append('?');
			end = matcher.end();
			placeholders.add(matcher.group(1));
		}
		sql.append(code.substring(end));
	}

	/**
	 * The ways the block and the signature can disagree, each with its own message: a {@code PlsqlOut}, a
	 * {@code :result} without a return type or the reverse, a placeholder without its parameter, and a parameter
	 * without its placeholder, unless {@link PlsqlTransient} leaves it out (#352). It is worth
	 * spending lines here: for a block there is no dictionary to catch the error later, and what is
	 * left is an {@code ORA-06550} pointing at text the user did not write (ours, with {@code ?}).
	 */
	private static void requireConsistentWithSignature(Method method, List<String> placeholders,
			int resultPosition) {

		boolean returnsValue = ReturnType.of(method) != void.class;
		if (returnsValue && resultPosition < 0) {
			throw new PlsqlMappingException("the method declares return type "
					+ ReturnType.of(method).getSimpleName() + ", but the block has no :result");
		}
		if (!returnsValue && resultPosition >= 0) {
			throw new PlsqlMappingException(
					"the method is void, but the block has :result; declare the return type or remove the :result");
		}

		Set<String> expected = new LinkedHashSet<>(placeholders);
		expected.remove(RESULT);
		expected.removeIf(RESULT::equalsIgnoreCase);

		List<String> declared = new ArrayList<>();
		for (Parameter parameter : method.getParameters()) {
			if (isTransient(parameter)) {
				if (OutParameters.isDeclaredBy(parameter)) {
					throw new PlsqlMappingException("parameter " + labelOf(method, parameter) + " is @PlsqlTransient,"
							+ " which leaves it out of the block, and a PlsqlOut, which is an output of the block: remove"
							+ " the mark, or the parameter");
				}
				requireOnlyTransient(method, parameter);
				if (parameter.isNamePresent() && expected.contains(parameter.getName())) {
					throw new PlsqlMappingException("parameter " + parameter.getName() + " is @PlsqlTransient, which"
							+ " leaves it out of the block, but the block uses it as :" + parameter.getName()
							+ "; remove the mark, or the placeholder");
				}
			} else {
				declared.add(nameOf(method, parameter));
				if (OutParameters.isDeclaredBy(parameter) && OutParameters.valueTypeOf(parameter) == null) {
					throw new PlsqlMappingException("parameter " + labelOf(method, parameter) + " is a raw PlsqlOut;"
							+ " declare what it holds, as in PlsqlOut<Integer>");
				}
			}
		}

		List<String> unmatched = expected.stream().filter(n -> !declared.contains(n)).toList();
		if (!unmatched.isEmpty()) {
			throw new PlsqlMappingException("the block uses " + unmatched
					+ ", which matches no parameter. Declared: " + declared
					+ ". Use @PlsqlParam to declare the name.");
		}

		// the other way round (#352): its value would be left out of the call without a word
		List<String> unused = declared.stream().filter(n -> !expected.contains(n)).toList();
		if (!unused.isEmpty()) {
			String has = expected.isEmpty() ? "none"
					: expected.stream().map(n -> ":" + n).collect(java.util.stream.Collectors.joining(", ", "[", "]"));
			throw new PlsqlMappingException((unused.size() == 1 ? "parameter " + unused.get(0) + " matches"
					: "parameters " + String.join(", ", unused) + " match") + " no placeholder of the block, which has "
					+ has + "; use " + (unused.size() == 1 ? "it, as :" + unused.get(0) : "each, as :name")
					+ ", remove it, or mark it @PlsqlTransient if the block is meant to leave it out");
		}

		requireOutputsOnce(method, placeholders);
	}

	/**
	 * An output takes a single placeholder (#356): each occurrence is a bind of its own, so a second one would be
	 * another variable, read or written apart from the first, and which of them is the output would be a guess.
	 * Binding them by name is no way out either: the driver refuses a name used twice ({@code ORA-17135}).
	 */
	private static void requireOutputsOnce(Method method, List<String> placeholders) {
		for (Parameter parameter : method.getParameters()) {
			if (!OutParameters.isDeclaredBy(parameter) || isTransient(parameter)) {
				continue;
			}
			String name = nameOf(method, parameter);
			long uses = placeholders.stream().filter(name::equals).count();
			if (uses > 1) {
				throw new PlsqlMappingException("parameter " + name + " is a PlsqlOut, and the block uses :" + name + " "
						+ uses + " times; an output takes a single placeholder, since each one is a bind of its own: use :"
						+ name + " once, and read the input from another parameter, as in :" + name + " := :current + 1");
			}
		}
	}

	/**
	 * A block that reaches into an output's placeholder, as in {@code :v.origin := 'SP'} or {@code :v(1)} (#370):
	 * Oracle does not carry a field or an element of a placeholder back. A RECORD's field written came back
	 * {@code null} without a word, an OBJECT's attribute or an element written failed with {@code ORA-06530} or
	 * {@code ORA-06531}, and one read failed with {@code ORA-17021}. A method called as a statement of its own, as in
	 * {@code :v.extend;}, and a field of an element, as in {@code :v(1).street := 'x'}, are carried back, and are not
	 * refused: {@link OutputReach} tells them apart.
	 */
	private static void requireNoReachIntoOutputs(Method method, String text, boolean hasResult) {
		Set<String> outputs = new LinkedHashSet<>();
		for (Parameter parameter : method.getParameters()) {
			if (OutParameters.isDeclaredBy(parameter) && !isTransient(parameter)) {
				outputs.add(nameOf(method, parameter));
			}
		}
		OutputReach.of(text, name -> outputs.contains(name) || (hasResult && RESULT.equalsIgnoreCase(name)))
				.ifPresent(reach -> {
					String name = reach.substring(1).split("[^A-Za-z0-9_]", 2)[0];
					String output = outputs.contains(name) ? "parameter " + name + " is a PlsqlOut"
							: ":" + name + " is the block's output";
					throw new PlsqlMappingException(output + ", and the block reaches into it with " + reach
							+ ", which Oracle does not carry back: a field or an element of a placeholder, written,"
							+ " comes back null or fails with ORA-06530 or ORA-06531, and read, fails with ORA-17021."
							+ " Assign it whole, as in :" + name + " := type(...), or hand :" + name
							+ " to a routine that fills it, as in pkg.fill(:" + name + ")");
				});
	}

	/**
	 * A block that writes into an input's placeholder, as in {@code :x := 5} or {@code select ... into :x} (#372): an
	 * input is bound {@code IN} only, and each {@code :x} is a bind of its own, so the write reached neither the caller
	 * nor a later {@code :x}, without a word. {@link InputWrite} refuses only what is a write for certain: an input handed
	 * to a routine may only feed it.
	 */
	private static void requireNoWriteIntoInputs(Method method, String text) {
		Set<String> inputs = new LinkedHashSet<>();
		for (Parameter parameter : method.getParameters()) {
			if (!OutParameters.isDeclaredBy(parameter) && !isTransient(parameter)) {
				inputs.add(nameOf(method, parameter));
			}
		}
		InputWrite.of(text, inputs::contains).ifPresent(write -> {
			String name = write.substring(write.indexOf(':') + 1).split("[^A-Za-z0-9_]", 2)[0];
			throw new PlsqlMappingException("parameter " + name + " is an input, and the block writes into it with "
					+ write + ", which goes nowhere: an input is bound IN only, and each :" + name + " is a bind of its"
					+ " own, so neither the caller nor a later :" + name + " sees what the block wrote. Declare it a"
					+ " PlsqlOut if the value should come back, or write into a variable of the block, as in declare v"
					+ " number := :" + name + "; begin v := v + 1; ... end;");
		});
	}

	/**
	 * Whether the parameter is {@link PlsqlTransient}: the application's own, which the block leaves out, as one it
	 * does not use yet. It takes no placeholder, nor any check of its type.
	 */
	public static boolean isTransient(Parameter parameter) {
		return parameter.isAnnotationPresent(PlsqlTransient.class);
	}

	/** Another of the library's marks on a parameter that reaches nothing would say something of nothing. */
	private static void requireOnlyTransient(Method method, Parameter parameter) {
		for (Annotation annotation : parameter.getAnnotations()) {
			if (annotation.annotationType() != PlsqlTransient.class
					&& annotation.annotationType().getPackageName().startsWith(PlsqlTransient.class.getPackageName())) {
				throw new PlsqlMappingException("parameter " + labelOf(method, parameter) + " is @PlsqlTransient,"
						+ " which leaves it out of the block, and @" + annotation.annotationType().getSimpleName()
						+ ", which only a parameter that reaches it uses: keep one");
			}
		}
	}

	/**
	 * How a message names a parameter that may have no name: its Java name, or, compiled without {@code -parameters},
	 * its position, {@code #2}, rather than the {@code arg1} nobody wrote.
	 */
	public static String labelOf(Method method, Parameter parameter) {
		if (parameter.isNamePresent()) {
			return parameter.getName();
		}
		return "#" + (java.util.Arrays.asList(method.getParameters()).indexOf(parameter) + 1);
	}

	/**
	 * The parameter name comes from {@link PlsqlParam} or from reflection. Without either, the name
	 * would be {@code arg0} (compiled without {@code -parameters}), and then it is better to say so
	 * than to let the binding go wrong silently.
	 */
	public static String nameOf(Method method, Parameter parameter) {
		PlsqlParam named = parameter.getAnnotation(PlsqlParam.class);
		if (named != null) {
			return named.value();
		}
		if (!parameter.isNamePresent()) {
			throw new PlsqlMappingException(
					"parameter names are not in the bytecode (compile with -parameters)"
					+ " or use @PlsqlParam on each one");
		}
		return parameter.getName();
	}

	/**
	 * A type the author of the block named, in {@code resultType} or in {@link PlsqlType} on a
	 * parameter: a composite or a collection, never both. The block has no dictionary entry, but the
	 * type does.
	 */
	public record DeclaredType(CompositeType composite, CollectionType collection) {

		public boolean isCollection() {
			return collection != null;
		}

		/** A package's {@code INDEX BY} table's, as {@code PLS_INTEGER}, or {@code null}: its collection's (#611). */
		public String indexBy() {
			return collection == null ? null : collection.indexBy();
		}

		/** Whether it is a package's {@code INDEX BY} table, which the driver reads but writes from index 0. */
		public boolean isIndexBy() {
			return indexBy() != null;
		}
	}

	/**
	 * Resolves the name as PL/SQL would, following the table in {@link CompositeType}: {@code TYPE},
	 * {@code PACKAGE.TYPE}, {@code SCHEMA.TYPE}, {@code SCHEMA.PACKAGE.TYPE}, {@code TABLE%ROWTYPE} and
	 * {@code SCHEMA.TABLE%ROWTYPE}. A name without a schema is looked up in the session's, then through a private
	 * synonym and a public one; in {@code A.B}, a package {@code A} of the session's schema comes before a schema
	 * {@code A}, as in PL/SQL. Only the {@code typecode} tells a collection apart from an OBJECT or a RECORD; a name the
	 * dictionary does not know is left to {@link io.github.rponte.penitent.internal.binding.TypeBinding}, which says it
	 * does not exist.
	 */
	public static DeclaredType declaredType(TypeDescriptions types, Dictionary dictionary, String schema,
			String declared) {
		String typeName = RoutineMetadata.normalizeTypeName(declared);
		if (typeName.endsWith("%ROWTYPE")) {
			return rowType(types, dictionary, schema, declared.strip().substring(0, declared.strip().length()
					- "%ROWTYPE".length()), typeName);
		}
		List<String> parts = RoutineMetadata.normalizeParts(declared);
		if (parts.size() == 3) {
			ObjectName pkg = dictionary.objectBehind(parts.get(0), parts.get(1), true, "PACKAGE").orElse(null);
			return packageType(types, dictionary, pkg != null ? pkg : new ObjectName(parts.get(0), parts.get(1)), parts.get(2),
					pkg != null);
		}
		if (parts.size() == 2) {
			ObjectName pkg = dictionary.objectBehind(schema, parts.get(0), false, "PACKAGE").orElse(null);
			if (pkg != null && hasPackageType(types, dictionary, pkg, parts.get(1))) {
				return packageType(types, dictionary, pkg, parts.get(1), true);
			}
			ObjectName type = dictionary.objectBehind(parts.get(0), parts.get(1), true, "TYPE").orElse(null);
			if (type != null) {
				return schemaType(types, dictionary, type);
			}
			return packageType(types, dictionary, new ObjectName(schema, parts.get(0)), parts.get(1), pkg != null);
		}
		if (parts.size() != 1) {
			throw new PlsqlMappingException("type " + declared + ": declare TYPE, PACKAGE.TYPE, SCHEMA.TYPE,"
					+ " SCHEMA.PACKAGE.TYPE or TABLE%ROWTYPE, with or without its schema");
		}
		ObjectName type = dictionary.objectBehind(schema, parts.get(0), false, "TYPE").orElse(null);
		return schemaType(types, dictionary, type != null ? type : new ObjectName(schema, parts.get(0)));
	}

	private static DeclaredType rowType(TypeDescriptions types, Dictionary dictionary, String schema, String table, String typeName) {
		List<String> parts = RoutineMetadata.normalizeParts(table);
		ObjectName resolved = parts.size() == 2
				? dictionary.objectBehind(parts.get(0), parts.get(1), true, "TABLE", "VIEW").orElse(null)
				: dictionary.objectBehind(schema, parts.get(0), false, "TABLE", "VIEW").orElse(null);
		if (resolved == null) {
			return new DeclaredType(new CompositeType(CompositeType.Kind.ROWTYPE, schema, null,
					typeName.substring(0, typeName.length() - "%ROWTYPE".length()), typeName), null);
		}
		return new DeclaredType(new CompositeType(CompositeType.Kind.ROWTYPE, resolved.owner(), null, resolved.name(),
				resolved.name() + "%ROWTYPE"), null);
	}

	private static boolean hasPackageType(TypeDescriptions types, Dictionary dictionary, ObjectName pkg, String name) {
		return types.typecode(new TypeDescription.TypeName(pkg.owner(), pkg.name(), name), dictionary).isPresent();
	}

	/**
	 * A type of {@code pkg}, a collection or else a RECORD; {@code found} when the package is there, or else left to
	 * {@link io.github.rponte.penitent.internal.binding.TypeBinding}, which says why it is not, as through a broken
	 * synonym or a database link.
	 */
	private static DeclaredType packageType(TypeDescriptions types, Dictionary dictionary, ObjectName pkg, String name,
			boolean found) {
		Optional<String> typecode = types.typecode(new TypeDescription.TypeName(pkg.owner(), pkg.name(), name),
				dictionary);
		if (found && typecode.isEmpty() && !dictionary.dialect().hasPlsqlTypeViews()) {
			// Oracle 11.2 has no view of a package's types: they are read from the arguments of its routines, and
			// one no routine takes or returns, as one only blocks use, cannot be told a RECORD or a collection (#722)
			throw new PlsqlMappingException("type " + pkg.name() + "." + name + " is not described on Oracle 11.2,"
					+ " whose dictionary describes a package's types only through the arguments of its routines, and no"
					+ " routine of " + pkg.name() + " takes or returns it, if it exists: declare it as a type of the"
					+ " schema, with CREATE TYPE, or name a type of the package that a routine takes or returns");
		}
		boolean collection = typecode.filter("COLLECTION"::equals).isPresent();
		return collection
				? new DeclaredType(null, RoutineMetadata.collectionTypeOf(types, dictionary, pkg.owner(), pkg.name(), name))
				: new DeclaredType(new CompositeType(CompositeType.Kind.PLSQL_RECORD, pkg.owner(), pkg.name(), name,
						pkg.name() + "." + name), null);
	}

	private static DeclaredType schemaType(TypeDescriptions types, Dictionary dictionary, ObjectName type) {
		boolean collection = types.typecode(new TypeDescription.TypeName(type.owner(), null, type.name()), dictionary)
				.filter("COLLECTION"::equals).isPresent();
		return collection
				? new DeclaredType(null, RoutineMetadata.collectionTypeOf(types, dictionary, type.owner(), null, type.name()))
				: new DeclaredType(new CompositeType(CompositeType.Kind.OBJECT, type.owner(), null, type.name(),
						type.name()), null);
	}
}
