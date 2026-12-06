package io.github.rponte.penitent.mock.internal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;

import org.antlr.v4.runtime.ParserRuleContext;

import ch.islandsql.grammar.IslandSqlDocument;
import ch.islandsql.grammar.IslandSqlParser.FunctionDefinitionContext;
import ch.islandsql.grammar.IslandSqlParser.ParameterDeclarationContext;
import ch.islandsql.grammar.IslandSqlParser.PlsqlFunctionSourceContext;
import ch.islandsql.grammar.IslandSqlParser.PlsqlProcedureSourceContext;
import ch.islandsql.grammar.IslandSqlParser.ProcedureDefinitionContext;

import io.github.rponte.penitent.internal.metadata.RoutineMetadata;

/**
 * A package body, as the database has it, with the stubbed subprograms rewritten. Only the declare section and the
 * body of each stubbed subprogram change: its heading, and so {@code %TYPE}, {@code SUBTYPE} and {@code DEFAULT},
 * and every other subprogram, private ones included, stay as written.
 */
final class BodyRewriter {

	/**
	 * A stubbed subprogram: the routine it is, and its stubs, the last one winning, as in Mockito; and, for each IN
	 * parameter of a composite type that the mocks write as JSON, the function that does, by the parameter's name
	 * (see {@link #recordedComposite}); and the function that removes paths from that JSON, for a value compared but
	 * for some of its attributes (see {@link Matcher.EqualIgnoring}), or {@code null} when no stub needs it.
	 */
	record Subprogram(RoutineMetadata routine, List<StubbedCall> stubs, Map<String, String> serializers,
			String stripper) {

		Subprogram(RoutineMetadata routine, List<StubbedCall> stubs) {
			this(routine, stubs, Map.of(), null);
		}
	}

	/**
	 * A stub, with each parameter of the routine matched to the Java argument that binds to it; and how a call no stub
	 * matches shows it (#320): its IN arguments as the test wrote them, a value in the form an argument is shown in.
	 */
	record StubbedCall(Map<String, Matcher> byParameter, Stub.Action action, String shown) {

		StubbedCall(Map<String, Matcher> byParameter, Stub.Action action) {
			this(byParameter, action, null);
		}
	}

	/** The arguments a call no stub matches shows at most, in bytes: a message holds 2,048. */
	static final int ARGUMENTS_SHOWN = 1_000;

	/** The stubs a call no stub matches shows at most, in bytes, beside the arguments and the routine's name. */
	static final int STUBS_SHOWN = 700;

	/** What a recorded call holds for an argument of an object type, a collection or a record. */
	static final String NOT_RECORDED = "(not recorded)";

	private BodyRewriter() {
	}

	/** An object type, a collection, a record or a cursor: no PL/SQL literal stands for it, nor JSON_ARRAY takes it. */
	static boolean composite(RoutineMetadata.Argument argument) {
		return argument.isStruct() || argument.isCollection() || argument.isCursor();
	}

	static String rewrite(String qualifiedPackage, String body, List<Subprogram> subprograms) {
		return rewrite(qualifiedPackage, body, subprograms, new LinkedHashMap<>());
	}

	/** As {@link #rewrite}, also putting each generated subprogram, whole, under its {@link #callKey}. */
	static String rewrite(String qualifiedPackage, String body, List<Subprogram> subprograms,
			Map<String, String> generatedByCall) {
		IslandSqlDocument document = IslandSqlDocument.parse(body);
		if (!document.getSyntaxErrors().isEmpty()) {
			throw new IllegalStateException("the body of " + qualifiedPackage + " could not be parsed, so it cannot be"
					+ " mocked: " + document.getSyntaxErrors());
		}
		Map<ParserRuleContext, Subprogram> found = new LinkedHashMap<>();
		for (Subprogram subprogram : subprograms) {
			Subprogram other = found.put(definitionOf(document, qualifiedPackage, subprogram.routine()), subprogram);
			if (other != null) {
				// each interface binds its own parameters, and the calls are recorded by them: one list per routine
				throw new IllegalStateException(subprogram.routine().qualifiedName() + " is stubbed in this test"
						+ " through interfaces that bind it differently, " + other.routine().parameters().stream()
								.map(RoutineMetadata.Argument::name).toList()
						+ " and " + subprogram.routine().parameters().stream().map(RoutineMetadata.Argument::name)
								.toList()
						+ ", by position and by name or in another order: stub a routine through one interface in"
						+ " a test");
			}
		}
		// from the end of the text backwards, so that each replacement leaves the positions before it valid
		List<ParserRuleContext> definitions = new ArrayList<>(found.keySet());
		definitions.sort(Comparator.comparingInt((ParserRuleContext d) -> d.getStart().getStartIndex()).reversed());
		StringBuilder text = new StringBuilder(body);
		for (ParserRuleContext definition : definitions) {
			ParserRuleContext from = declareSectionOf(definition) != null ? declareSectionOf(definition)
					: bodyOf(definition);
			int start = from.getStart().getStartIndex();
			// from right after IS or AS: the generated code brings its own line breaks and indentation
			while (start > 0 && Character.isWhitespace(body.charAt(start - 1))) {
				start--;
			}
			int stop = bodyOf(definition).getStop().getStopIndex() + 1;
			String generated = generate(found.get(definition), nameOf(definition));
			// the body of a subprogram, in IslandSQL, ends with its semicolon
			String replacement = body.substring(start, stop).stripTrailing().endsWith(";") ? generated + ";" : generated;
			text.replace(start, stop, replacement);
			generatedByCall.put(callKey(found.get(definition).routine()),
					body.substring(definition.getStart().getStartIndex(), start) + replacement);
		}
		return text.toString();
	}

	private static String generate(Subprogram subprogram, String name) {
		RoutineMetadata routine = subprogram.routine();
		String qualified = routine.qualifiedName();
		List<RoutineMetadata.Argument> recorded = routine.parameters().stream()
				.filter(RoutineMetadata.Argument::isIn).toList();
		// a CLOB, which no argument overflows: a long text or a LOB is recorded whole, written by the library itself
		// (see JsonText), not by the database's JSON functions, which lack RETURNING CLOB before 18c (#343)
		JsonText.Writer writer = new JsonText.Writer();
		List<String> written = new ArrayList<>();
		StringBuilder prelude = new StringBuilder();
		StringBuilder code = new StringBuilder("\n    l_penitent_args CLOB;\n    l_penitent_cut VARCHAR2(4000);\n");
		// a BOOLEAN goes into SQL only from Oracle 23ai on: PL/SQL writes it as 'true' or 'false'. A composite the mocks
		// write as JSON is written once, for the recording and for the stubs to compare
		for (int i = 0; i < recorded.size(); i++) {
			RoutineMetadata.Argument argument = recorded.get(i);
			String serializer = subprogram.serializers().get(argument.name());
			if (serializer != null) {
				code.append("    l_penitent_json_").append(i + 1).append(" CLOB := ").append(serializer).append("(")
						.append(argument.name()).append(");\n");
				written.add(recordedComposite("l_penitent_json_" + (i + 1)));
			} else if (composite(argument)) {
				written.add("'\"" + NOT_RECORDED + "\"'");
			} else if (argument.isBoolean()) {
				code.append("    l_penitent_flag_").append(i + 1).append(" VARCHAR2(5) := CASE WHEN ")
						.append(argument.name()).append(" THEN 'true' WHEN NOT ").append(argument.name())
						.append(" THEN 'false' END;\n");
				written.add(JsonText.plain("l_penitent_flag_" + (i + 1)));
			} else if (national(argument)) {
				code.append("    l_penitent_text_").append(i + 1).append(" CLOB;\n");
				written.add(JsonText.plain("l_penitent_text_" + (i + 1)));
			} else if (argument.isJson()) {
				// Oracle's JSON type, from 21c on, where the database's JSON functions are whole
				code.append("    l_penitent_document_").append(i + 1).append(" CLOB;\n");
				prelude.append("    SELECT ").append(recordedJson(argument.name())).append(" INTO l_penitent_document_")
						.append(i + 1).append(" FROM DUAL;\n");
				written.add("l_penitent_document_" + (i + 1));
			} else {
				String scalar = writer.scalar(argument.dataType(), argument.name());
				if (scalar == null) {
					// a type the library does not write, as JSON_ARRAY takes it, if it does
					String variable = "l_penitent_value_" + (i + 1);
					code.append("    ").append(variable).append(" CLOB;\n");
					prelude.append("    SELECT JSON_ARRAY(").append(argument.name()).append(" NULL ON NULL RETURNING CLOB)")
							.append(" INTO ").append(variable).append(" FROM DUAL;\n");
					scalar = "SUBSTR(" + variable + ", 2, LENGTH(" + variable + ") - 2)";
				}
				written.add(scalar);
			}
		}
		// the arguments as a call no stub matches shows them, when not as recorded (see shownArguments)
		String shownArguments = shownArguments(subprogram, recorded, written, writer);
		String shown = shownArguments == null ? "l_penitent_args" : "l_penitent_shown";
		if (shownArguments != null) {
			code.append("    l_penitent_shown CLOB;\n");
		}
		code.append(writer.declarations());
		if (comparesDocuments(subprogram)) {
			code.append(SAME_DOCUMENT);
		}
		code.append("  BEGIN\n");
		// a national text, recorded as the hexadecimal of its AL16UTF16 bytes, in pieces UTL_I18N converts (#215): as
		// text, it went through the database's character set, which, if not Unicode, turns what it cannot hold into
		// one replacement character, so that two arguments would be one; and taken into SQL as it was, one of 16,383
		// characters of three bytes there came out with four characters more
		for (int i = 0; i < recorded.size(); i++) {
			RoutineMetadata.Argument argument = recorded.get(i);
			if (!argument.isBoolean() && national(argument)) {
				String parameter = argument.name();
				String variable = "l_penitent_text_" + (i + 1);
				String piece = lob(argument) ? "DBMS_LOB.SUBSTR(" + parameter + ", " + NATIONAL_PIECE + ", l_penitent_piece * "
						+ NATIONAL_PIECE + " + 1)" : "SUBSTR(" + parameter + ", l_penitent_piece * " + NATIONAL_PIECE + " + 1, "
						+ NATIONAL_PIECE + ")";
				code.append("    IF ").append(parameter).append(" IS NOT NULL THEN\n")
						.append("      ").append(variable).append(" := EMPTY_CLOB();\n")
						.append("      FOR l_penitent_piece IN 0 .. TRUNC((LENGTH(").append(parameter).append(") - 1) / ")
						.append(NATIONAL_PIECE).append(") LOOP\n")
						.append("        ").append(variable).append(" := ").append(variable)
						.append(" || RAWTOHEX(UTL_I18N.STRING_TO_RAW(").append(piece).append(", 'AL16UTF16'));\n")
						.append("      END LOOP;\n")
						.append("    END IF;\n");
			}
		}
		// a composite goes as the JSON the mocks wrote it as, and one they do not write is marked, keeping each one's
		// position
		code.append(prelude).append("    l_penitent_args := ").append(array(written)).append(";\n");
		code.append("    PENITENT_MOCK.record('").append(callKey(routine)).append("', l_penitent_args);\n");
		List<StubbedCall> stubs = new ArrayList<>(subprogram.stubs());
		java.util.Collections.reverse(stubs);
		for (StubbedCall stub : stubs) {
			StringJoiner condition = new StringJoiner(" AND ");
			StringBuilder outs = new StringBuilder();
			for (RoutineMetadata.Argument parameter : routine.parameters()) {
				Matcher matcher = stub.byParameter().get(parameter.name());
				if (matcher == null) {
					continue;
				}
				if (matcher instanceof Matcher.InOut inOut) {
					// an IN OUT: the condition on what came in, as for an IN parameter, and what goes out, set as an
					// OUT's. The condition is tested before any stub sets anything
					outs.append(parameter.name()).append(" := ").append(written(parameter, inOut.goesOut()))
							.append("; ");
					matcher = new Matcher.Equal(inOut.cameIn());
				}
				if (matcher instanceof Matcher.Out out) {
					outs.append(parameter.name()).append(" := ").append(written(parameter, out.value())).append("; ");
				} else {
					boolean byValue = matcher instanceof Matcher.Equal equal && equal.value() != null;
					String serializer = subprogram.serializers().get(parameter.name());
					// a LOB has no =: DBMS_LOB.COMPARE, which gives NULL when either side is, as = would. Nor has JSON:
					// JSON_EQUAL, which gives NULL for a NULL argument too. Nor has a composite, in general: both sides
					// written as JSON by the same function, attribute by attribute, are compared as text, what the
					// matcher leaves out removed from both
					String check = matcher instanceof Matcher.EqualIgnoring ignoring
							? compared("l_penitent_json_" + (recorded.indexOf(parameter) + 1), serializer + "("
									+ PlsqlLiterals.of(ignoring.value()) + ")", ignoring.leftOut(), subprogram.stripper())
							: byValue && serializer != null
							? compared("l_penitent_json_" + (recorded.indexOf(parameter) + 1), serializer
									+ "(" + PlsqlLiterals.of(((Matcher.Equal) matcher).value()) + ")", null, null)
							: byValue && ((Matcher.Equal) matcher).value() instanceof PlsqlLiterals.Document document
							? "l_penitent_same_document(" + parameter.name() + ", " + document.sql() + ")"
							: byValue && parameter.isJson()
							? "JSON_EQUAL(" + parameter.name() + ", " + written(parameter, ((Matcher.Equal) matcher).value())
									+ ")"
							: byValue && lob(parameter)
									? "DBMS_LOB.COMPARE(" + parameter.name() + ", "
											+ PlsqlLiterals.of(((Matcher.Equal) matcher).value()) + ") = 0"
									: matcher.condition(parameter.name());
					if (check != null) {
						condition.add(check);
					}
				}
			}
			code.append("    IF ").append(condition.length() == 0 ? "TRUE" : condition).append(" THEN\n      ")
					.append(outs).append(action(stub.action(), routine)).append("\n    END IF;\n");
		}
		// no stub matched (#320): the arguments as written, not as recorded, their start and their length when there is
		// more; and the stubs, as the test wrote them, the last first, as they were tried. A message holds 2,048 bytes
		code.append(shownArguments == null ? "" : shownArguments)
				.append("    l_penitent_cut := SUBSTRB(DBMS_LOB.SUBSTR(").append(shown).append(", ").append(ARGUMENTS_SHOWN)
				.append(", 1), 1, ").append(ARGUMENTS_SHOWN).append(");\n")
				.append("    RAISE_APPLICATION_ERROR(-20999, '").append(qualified)
				.append(": no stub matches the arguments ' || l_penitent_cut")
				.append(" || CASE WHEN DBMS_LOB.GETLENGTH(").append(shown).append(") > NVL(LENGTH(l_penitent_cut), 0) THEN")
				.append(" '... (' || DBMS_LOB.GETLENGTH(").append(shown).append(") || ' characters)' END || ")
				.append(PlsqlLiterals.of(shownStubs(stubs))).append(");\n  END ").append(name);
		return code.toString();
	}

	/**
	 * The code that writes the arguments as a call no stub matches shows them, into {@code l_penitent_shown}: as the
	 * recording, but a composite as its JSON and a JSON argument as its document, SQL {@code NULL} as {@code null} for
	 * both, rather than in {@code {"v": ...}}, which {@code verify} needs; a {@code BOOLEAN} as {@code true} or
	 * {@code false}; and national text as text, which a character the database's character set cannot hold may lose,
	 * where the recording keeps its bytes. {@code null} when every argument is shown as recorded, so that the message
	 * takes the recording itself.
	 */
	private static String shownArguments(Subprogram subprogram, List<RoutineMetadata.Argument> recorded,
			List<String> written, JsonText.Writer writer) {
		boolean asRecorded = recorded.stream().noneMatch(argument -> composite(argument) || argument.isBoolean()
				|| national(argument) || argument.isJson());
		if (asRecorded) {
			return null;
		}
		List<String> shown = new ArrayList<>();
		for (int i = 0; i < recorded.size(); i++) {
			RoutineMetadata.Argument argument = recorded.get(i);
			String document = "l_penitent_document_" + (i + 1);
			shown.add(subprogram.serializers().containsKey(argument.name()) ? "NVL(l_penitent_json_" + (i + 1) + ", 'null')"
					: composite(argument) ? written.get(i)
					: argument.isBoolean() ? "NVL(l_penitent_flag_" + (i + 1) + ", 'null')"
					: national(argument) ? writer.quoted("TO_CLOB(" + argument.name() + ")")
					// recorded as {"v":document}, or {} for SQL NULL: the document alone
					: argument.isJson() ? "CASE WHEN " + document + " = '{}' THEN TO_CLOB('null') ELSE SUBSTR(" + document + ", 6, "
							+ "LENGTH(" + document + ") - 6) END"
					: written.get(i));
		}
		return "    l_penitent_shown := " + array(shown) + ";\n";
	}

	/** The PL/SQL expression of a JSON array of {@code elements}, each a PL/SQL expression of its JSON text. */
	private static String array(List<String> elements) {
		if (elements.isEmpty()) {
			return "'[]'";
		}
		StringJoiner array = new StringJoiner(" || ',' || ", "'[' || ", " || ']'");
		elements.forEach(array::add);
		return array.toString();
	}

	/**
	 * The stubs, the last first, as a call no stub matches shows them: those that fit in {@link #STUBS_SHOWN} bytes,
	 * and how many more there are.
	 */
	private static String shownStubs(List<StubbedCall> lastFirst) {
		StringBuilder shown = new StringBuilder("; the stubs, the last first: ");
		int budget = STUBS_SHOWN - shown.length();
		int count = 0;
		for (StubbedCall stub : lastFirst) {
			String one = (count == 0 ? "" : ", ") + cut(stub.shown() == null ? "[?]" : stub.shown(), budget);
			int more = lastFirst.size() - count - 1;
			String tail = more == 0 ? "" : ", ... and " + more + " more";
			if (bytes(one) + bytes(tail) > budget && count > 0) {
				return shown.append(", ... and ").append(lastFirst.size() - count).append(" more").toString();
			}
			shown.append(one);
			budget -= bytes(one);
			count++;
		}
		return shown.toString();
	}

	/** {@code text}, cut so that it takes {@code bytes} at most, with an ellipsis when it is. */
	private static String cut(String text, int bytes) {
		if (bytes(text) <= bytes) {
			return text;
		}
		StringBuilder cut = new StringBuilder();
		for (int i = 0; i < text.length(); i = text.offsetByCodePoints(i, 1)) {
			String next = new String(Character.toChars(text.codePointAt(i)));
			if (bytes(cut + next) + 3 > bytes) {
				break;
			}
			cut.append(next);
		}
		return cut.append("...").toString();
	}

	private static int bytes(String text) {
		return text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
	}

	/**
	 * Two composites written as JSON compared as text, each with the paths {@code leftOut} names removed by
	 * {@code stripper}, when there are.
	 */
	private static String compared(String argument, String value, String leftOut, String stripper) {
		if (leftOut == null) {
			return "DBMS_LOB.COMPARE(" + argument + ", " + value + ") = 0";
		}
		String paths = PlsqlLiterals.of(leftOut);
		return "DBMS_LOB.COMPARE(" + stripper + "(" + argument + ", " + paths + "), " + stripper + "(" + value + ", "
				+ paths + ")) = 0";
	}

	/**
	 * Whether a stub of {@code subprogram} matches a text argument by document, given a {@code PlsqlJson} (#325), for
	 * which the body declares {@link #SAME_DOCUMENT}.
	 */
	private static boolean comparesDocuments(Subprogram subprogram) {
		return subprogram.stubs().stream().flatMap(stub -> stub.byParameter().values().stream())
				.anyMatch(matcher -> matcher instanceof Matcher.Equal equal
						&& equal.value() instanceof PlsqlLiterals.Document
						|| matcher instanceof Matcher.InOut inOut && inOut.cameIn() instanceof PlsqlLiterals.Document);
	}

	/**
	 * Whether a text that came in is the document a stub expects, for a {@code VARCHAR2} or a {@code CLOB} given a
	 * {@code PlsqlJson} (#325): by {@code JSON_EQUAL}, as Oracle's {@code JSON} is, both sides in an object, as a
	 * recorded JSON argument is (see {@link #recordedJson}), so that a scalar at the top compares on 19c as on 23ai. SQL
	 * {@code NULL} is no document, and a text that is not JSON matches none, rather than failing the call.
	 */
	static final String SAME_DOCUMENT = String.format(java.util.Locale.ROOT, """
			    FUNCTION l_penitent_same_document(p_came_in CLOB, p_expected CLOB) RETURN BOOLEAN IS
			      l_same PLS_INTEGER;
			    BEGIN
			      IF p_came_in IS NULL THEN
			        RETURN FALSE;
			      END IF;
			      SELECT COUNT(*) INTO l_same FROM DUAL WHERE %s;
			      RETURN l_same = 1;
			    EXCEPTION
			      WHEN OTHERS THEN
			        RETURN FALSE;
			    END l_penitent_same_document;
			""", sameDocument("p_came_in", "p_expected"));

	/**
	 * The SQL condition that {@code cameIn}, a JSON text, is the document {@code expected} is, wrapped in an object each,
	 * as {@link #SAME_DOCUMENT} says; {@code verify} counts the recorded calls with it.
	 */
	static String sameDocument(String cameIn, String expected) {
		return "JSON_EQUAL(JSON_OBJECT('v' VALUE " + cameIn + " FORMAT JSON RETURNING CLOB), JSON_OBJECT('v' VALUE "
				+ expected + " FORMAT JSON RETURNING CLOB))";
	}

	private static String action(Stub.Action action, RoutineMetadata routine) {
		if (action instanceof Stub.Return returned) {
			return returned.function() ? "RETURN " + written(routine.returnValue().orElseThrow(), returned.value()) + ";"
					: "RETURN;";
		}
		if (action instanceof Stub.ApplicationError error) {
			return "RAISE_APPLICATION_ERROR(" + error.code() + ", " + PlsqlLiterals.of(error.message()) + ");";
		}
		return "RAISE " + ((Stub.Raise) action).name() + ";";
	}

	/**
	 * A value as PL/SQL writes it for {@code argument}: for Oracle's JSON type, its text, already checked by the core, as
	 * {@code JSON('...')}, which a long text's {@code TO_CLOB} pieces fit too; {@code NULL} as SQL {@code NULL}. Without
	 * {@code JSON(...)}, a text literal is of the wrong type for a JSON parameter, and the body does not compile.
	 */
	static String written(RoutineMetadata.Argument argument, Object value) {
		String literal = PlsqlLiterals.of(value);
		return argument.isJson() && value != null ? "JSON(" + literal + ")" : literal;
	}

	/**
	 * A JSON argument as a call records it: {@code {"v": document}}, and {@code {}} for SQL {@code NULL}, since
	 * {@code ABSENT ON NULL} leaves the member out. In {@code JSON_ARRAY}, a SQL {@code NULL} and the JSON {@code null}
	 * would both be {@code null}; recorded so, {@code verify} tells them apart with {@code JSON_EXISTS}, and compares
	 * objects with objects, which 21c needs for a scalar at the top. Measured on 23ai and 21c (#133).
	 */
	static String recordedJson(String name) {
		return "JSON_OBJECT('v' VALUE " + name + " ABSENT ON NULL RETURNING CLOB)";
	}

	/**
	 * A composite argument as a call records it, from {@code json}, the JSON the mocks wrote it as: {@code {"v":
	 * value}}, and {@code {}} for SQL {@code NULL}, as a JSON argument is (see {@link #recordedJson}), so that
	 * {@code verify} tells a {@code NULL} object from one whose attributes are. The text {@code JSON_OBJECT} wrote,
	 * which keeps a value given {@code FORMAT JSON} as it is.
	 */
	static String recordedComposite(String json) {
		return "CASE WHEN " + json + " IS NULL THEN TO_CLOB('{}') ELSE '{\"v\":' || " + json + " || '}' END";
	}

	/** The characters of a national text converted at once: 16,000 bytes in AL16UTF16, under a RAW's 32,767. */
	private static final int NATIONAL_PIECE = 8_000;

	/** An {@code NVARCHAR2}, an {@code NCHAR} or an {@code NCLOB}: a text in the national character set. */
	static boolean national(RoutineMetadata.Argument argument) {
		String type = argument.dataType();
		return type.equals("NVARCHAR2") || type.equals("NCHAR") || type.equals("NCLOB");
	}

	/** A {@code CLOB}, an {@code NCLOB} or a {@code BLOB}, which PL/SQL does not compare with {@code =}. */
	static boolean lob(RoutineMetadata.Argument parameter) {
		return parameter.dataType().endsWith("LOB");
	}

	/**
	 * How a call of {@code routine} is recorded: its name and its parameters, and a hash of their types, which tell
	 * overloads apart, even those with the same names (#288). The hash keeps the key short, as the table's column is.
	 */
	static String callKey(RoutineMetadata routine) {
		StringJoiner key = new StringJoiner(",", routine.qualifiedName() + "(", ")");
		StringJoiner types = new StringJoiner(",");
		routine.parameters().forEach(parameter -> {
			key.add(parameter.name());
			types.add(parameter.dataType() + "/" + parameter.typeOwner() + "." + parameter.typeName() + "."
					+ parameter.typeSubname());
		});
		return key + "#" + Integer.toHexString(types.toString().hashCode());
	}

	/**
	 * The one definition of {@code routine}: same name, and each of its parameters at the position the dictionary gives
	 * it. Bound by name, the routine has its parameters in the order of the Java method, and only those the method
	 * declares, a parameter with a {@code DEFAULT} left out; so they are found by position, not compared as a list.
	 */
	private static ParserRuleContext definitionOf(IslandSqlDocument document, String qualifiedPackage,
			RoutineMetadata routine) {
		List<String> wanted = routine.parameters().stream().map(RoutineMetadata.Argument::name).toList();
		List<ParserRuleContext> definitions = new ArrayList<>();
		definitions.addAll(document.getAllContentsOfType(FunctionDefinitionContext.class));
		definitions.addAll(document.getAllContentsOfType(ProcedureDefinitionContext.class));
		// a standalone routine is a CREATE of its own, whose source has a declare section and a body as well
		definitions.addAll(document.getAllContentsOfType(PlsqlFunctionSourceContext.class));
		definitions.addAll(document.getAllContentsOfType(PlsqlProcedureSourceContext.class));
		List<ParserRuleContext> matching = definitions.stream()
				.filter(definition -> identifier(nameOf(definition)).equals(routine.routineName()))
				.filter(definition -> declares(definition, routine))
				.toList();
		if (matching.size() > 1) {
			matching = byTypes(matching, routine);
		}
		if (matching.size() != 1) {
			throw new IllegalStateException(matching.size() + " definitions of " + routine.routineName() + wanted
					+ " were found in the body of " + qualifiedPackage + ", where exactly one was expected");
		}
		return matching.get(0);
	}

	/** Whether {@code definition} has each parameter of {@code routine} at its position, and no more without them. */
	private static boolean declares(ParserRuleContext definition, RoutineMetadata routine) {
		List<String> declared = parametersOf(definition).stream()
				.map(parameter -> identifier(parameter.parameter.getText())).toList();
		if (!routine.byName()) {
			return declared.equals(routine.parameters().stream().map(RoutineMetadata.Argument::name).toList());
		}
		for (RoutineMetadata.Argument parameter : routine.parameters()) {
			int index = parameter.position() - 1;
			if (index < 0 || index >= declared.size() || !declared.get(index).equals(parameter.name())) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Among definitions with the same parameter names, those whose types are the routine's (#288): PL/SQL overloads
	 * may differ in the types alone. A parameter's type, as the body writes it, is compared with the dictionary's: a
	 * type it cannot tell, a {@code %TYPE}, a {@code SUBTYPE} or a type named through a synonym, neither fits nor
	 * excludes; a built-in type of another family, as a {@code BLOB} for a {@code CLOB}, excludes. The definition that
	 * fits best, if one does, is the routine's; else all of them stay, and the caller says so.
	 */
	private static List<ParserRuleContext> byTypes(List<ParserRuleContext> definitions, RoutineMetadata routine) {
		Map<ParserRuleContext, Integer> scores = new LinkedHashMap<>();
		for (ParserRuleContext definition : definitions) {
			List<ParameterDeclarationContext> declared = parametersOf(definition);
			int total = 0;
			for (RoutineMetadata.Argument parameter : routine.parameters()) {
				int index = parameter.position() - 1;
				int score = index < declared.size() ? typeScore(declared.get(index).type.getText(), parameter) : 0;
				if (score == 0) {
					total = -1;
					break;
				}
				total += score;
			}
			if (total >= 0) {
				scores.put(definition, total);
			}
		}
		int best = scores.values().stream().max(Integer::compare).orElse(-1);
		List<ParserRuleContext> fitting = scores.entrySet().stream().filter(entry -> entry.getValue() == best)
				.map(Map.Entry::getKey).toList();
		return fitting.size() == 1 ? fitting : definitions;
	}

	/** 2 when the written type is the argument's, 1 when it cannot be told, 0 when it is another. */
	private static int typeScore(String written, RoutineMetadata.Argument argument) {
		String text = written.replace("\"", "").toUpperCase(Locale.ROOT);
		String family = familyOfWritten(text);
		if (argument.isStruct() || argument.isCollection()) {
			if (family != null) {
				return 0;
			}
			String last = text.substring(text.lastIndexOf('.') + 1);
			String named = argument.typeSubname() != null ? argument.typeSubname() : argument.typeName();
			return last.equals(named) ? 2 : 1;
		}
		String argumentFamily = familyOfDictionary(argument.dataType());
		if (family == null || argumentFamily == null) {
			return 1;
		}
		return family.equals(argumentFamily) ? 2 : 0;
	}

	/** The family of a built-in type as a body writes it, its tokens joined, or {@code null} for any other type. */
	private static String familyOfWritten(String text) {
		if (text.endsWith("%TYPE") || text.endsWith("%ROWTYPE")) {
			return null;
		}
		String base = text.contains("(") ? text.substring(0, text.indexOf('(')) : text;
		// TIMESTAMP, TIMESTAMP(6), TIMESTAMP(6)WITHTIMEZONE..., but not a type named TIMESTAMP_T
		if (base.equals("TIMESTAMP") || base.startsWith("TIMESTAMPWITH")) {
			return text.contains("WITHLOCALTIMEZONE") ? "TSLTZ" : text.contains("WITHTIMEZONE") ? "TSTZ" : "TS";
		}
		if (base.startsWith("INTERVALDAY")) {
			return "IDS";
		}
		if (base.startsWith("INTERVALYEAR")) {
			return "IYM";
		}
		return switch (base) {
			case "VARCHAR2", "VARCHAR", "STRING", "CHAR", "CHARACTER", "NVARCHAR2", "NCHAR", "LONG" -> "TEXT";
			case "CLOB", "NCLOB" -> "CLOB";
			case "BLOB" -> "BLOB";
			case "BFILE" -> "BFILE";
			case "RAW", "LONGRAW" -> "RAW";
			case "NUMBER", "NUMERIC", "DECIMAL", "DEC", "INTEGER", "INT", "SMALLINT", "REAL", "DOUBLEPRECISION",
					"FLOAT" -> "NUMBER";
			case "PLS_INTEGER", "BINARY_INTEGER", "NATURAL", "NATURALN", "POSITIVE", "POSITIVEN", "SIGNTYPE",
					"SIMPLE_INTEGER" -> "PLS_INTEGER";
			case "BINARY_DOUBLE" -> "BINARY_DOUBLE";
			case "BINARY_FLOAT" -> "BINARY_FLOAT";
			case "DATE" -> "DATE";
			case "BOOLEAN" -> "BOOLEAN";
			case "ROWID", "UROWID" -> "ROWID";
			case "JSON" -> "JSON";
			case "XMLTYPE", "SYS.XMLTYPE" -> "XMLTYPE";
			default -> null;
		};
	}

	/** The family of a type as the dictionary's {@code DATA_TYPE} names it, or {@code null} for one not known. */
	private static String familyOfDictionary(String dataType) {
		if (dataType.contains("BOOLEAN")) {
			return "BOOLEAN";
		}
		if (dataType.contains("PLS_INTEGER") || dataType.contains("BINARY_INTEGER")) {
			return "PLS_INTEGER";
		}
		if (dataType.startsWith("TIMESTAMP")) {
			return dataType.contains("LOCAL") ? "TSLTZ" : dataType.contains("TIME ZONE") ? "TSTZ" : "TS";
		}
		if (dataType.startsWith("INTERVAL DAY")) {
			return "IDS";
		}
		if (dataType.startsWith("INTERVAL YEAR")) {
			return "IYM";
		}
		return switch (dataType) {
			case "VARCHAR2", "CHAR", "NVARCHAR2", "NCHAR", "LONG" -> "TEXT";
			case "CLOB", "NCLOB" -> "CLOB";
			case "BLOB" -> "BLOB";
			case "BFILE" -> "BFILE";
			case "RAW", "LONG RAW" -> "RAW";
			case "NUMBER", "FLOAT" -> "NUMBER";
			case "BINARY_DOUBLE" -> "BINARY_DOUBLE";
			case "BINARY_FLOAT" -> "BINARY_FLOAT";
			case "DATE" -> "DATE";
			case "ROWID", "UROWID" -> "ROWID";
			case "JSON" -> "JSON";
			case "OPAQUE/XMLTYPE" -> "XMLTYPE";
			default -> null;
		};
	}

	private static String identifier(String text) {
		return text.startsWith("\"") ? RoutineMetadata.normalize(text) : text.toUpperCase(Locale.ROOT);
	}

	private static String nameOf(ParserRuleContext definition) {
		if (definition instanceof FunctionDefinitionContext function) {
			return function.functionHeading().functionName.getText();
		}
		if (definition instanceof ProcedureDefinitionContext procedure) {
			return procedure.procedureHeading().procedure.getText();
		}
		return definition instanceof PlsqlFunctionSourceContext function ? function.functionName.getText()
				: ((PlsqlProcedureSourceContext) definition).procedureName.getText();
	}

	private static List<ParameterDeclarationContext> parametersOf(ParserRuleContext definition) {
		if (definition instanceof FunctionDefinitionContext function) {
			return function.functionHeading().parameterDeclaration();
		}
		if (definition instanceof ProcedureDefinitionContext procedure) {
			return procedure.procedureHeading().parameterDeclaration();
		}
		return definition instanceof PlsqlFunctionSourceContext function ? function.parameterDeclaration()
				: ((PlsqlProcedureSourceContext) definition).parameterDeclaration();
	}

	private static ParserRuleContext declareSectionOf(ParserRuleContext definition) {
		if (definition instanceof FunctionDefinitionContext function) {
			return function.declareSection();
		}
		if (definition instanceof ProcedureDefinitionContext procedure) {
			return procedure.declareSection();
		}
		return definition instanceof PlsqlFunctionSourceContext function ? function.declareSection()
				: ((PlsqlProcedureSourceContext) definition).declareSection();
	}

	private static ParserRuleContext bodyOf(ParserRuleContext definition) {
		if (definition instanceof FunctionDefinitionContext function) {
			return function.body();
		}
		if (definition instanceof ProcedureDefinitionContext procedure) {
			return procedure.body();
		}
		return definition instanceof PlsqlFunctionSourceContext function ? function.body()
				: ((PlsqlProcedureSourceContext) definition).body();
	}
}
