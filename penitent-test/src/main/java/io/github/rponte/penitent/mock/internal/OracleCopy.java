package io.github.rponte.penitent.mock.internal;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.tree.ParseTree;

import ch.islandsql.grammar.IslandSqlDocument;
import ch.islandsql.grammar.IslandSqlParser.ConstantDeclarationContext;
import ch.islandsql.grammar.IslandSqlParser.CreatePackageContext;
import ch.islandsql.grammar.IslandSqlParser.CursorDeclarationContext;
import ch.islandsql.grammar.IslandSqlParser.CursorDefinitionContext;
import ch.islandsql.grammar.IslandSqlParser.FunctionDeclarationContext;
import ch.islandsql.grammar.IslandSqlParser.InvokerRightsclauseContext;
import ch.islandsql.grammar.IslandSqlParser.ItemDeclarationContext;
import ch.islandsql.grammar.IslandSqlParser.ItemlistItemContext;
import ch.islandsql.grammar.IslandSqlParser.ParameterDeclarationContext;
import ch.islandsql.grammar.IslandSqlParser.PragmaContext;
import ch.islandsql.grammar.IslandSqlParser.ProcedureDeclarationContext;
import ch.islandsql.grammar.IslandSqlParser.SubtypeDefinitionContext;
import ch.islandsql.grammar.IslandSqlParser.TypeDefinitionContext;
import ch.islandsql.grammar.IslandSqlParser.VariableDeclarationContext;

/**
 * A package of the schema of the mocks named as one of Oracle's, from Oracle's spec (#658, phase 2): what a mock of
 * Oracle's package is, compiled in the test's edition, where PL/SQL resolves the name without its owner to it before
 * the public synonym. PL/SQL types are nominal, so each type of the spec becomes a {@code SUBTYPE} of Oracle's, the
 * same type, which a value passes between the two as it is; each constant takes Oracle's value; and the body has
 * every routine call Oracle's, with its own parameters by name, so that a routine without a stub answers as the real
 * one. An exception the spec declares without a code is raised again as the copy's when Oracle's routine raises its
 * own, so that a handler naming it still catches it. What the copy cannot stand for is an obstacle: a variable, whose
 * state would be the copy's own; a pipelined function, called only in SQL; a cursor declared without its
 * query; an item it does not know.
 */
public final class OracleCopy {

	/** The spec, as {@code CREATE OR REPLACE PACKAGE}. */
	private final String spec;
	/** The body, as {@code CREATE OR REPLACE PACKAGE BODY}, every routine calling Oracle's. */
	private final String body;
	/** Why the copy cannot stand for Oracle's package, if it cannot. */
	private final List<Obstacle> obstacles;

	/** What keeps the copy from standing for Oracle's package: an item of the spec, by its kind and name. */
	public record Obstacle(Kind kind, String name) {
	}

	/** The kinds of {@link Obstacle}, in the order a refusal names them. */
	public enum Kind {
		PIPELINED, VARIABLE, CURSOR, UNKNOWN
	}

	private OracleCopy(String spec, String body, List<Obstacle> obstacles) {
		this.spec = spec;
		this.body = body;
		this.obstacles = List.copyOf(obstacles);
	}

	public String spec() {
		return spec;
	}

	public String body() {
		return body;
	}

	public List<Obstacle> obstacles() {
		return obstacles;
	}

	private static final Pattern CONSTANT = Pattern.compile("(?is)^\\s*(\\S+)\\s+CONSTANT\\s+(.*?)\\s*(?::=|\\bDEFAULT\\b)");
	private static final Pattern TYPE_NAME = Pattern.compile("(?is)^\\s*(?:SUB)?TYPE\\s+(\"[^\"]+\"|[A-Za-z][\\w$#]*)");
	private static final Pattern PRAGMA_NAME = Pattern.compile("(?is)^\\s*PRAGMA\\s+([A-Za-z_]+)");
	private static final Pattern PIPELINED = Pattern.compile("(?i)\\bPIPELINED\\b");

	/**
	 * Pragmas the copy keeps in its spec: the others are Oracle's own, as {@code SUPPLEMENTAL_LOG_DATA}, or
	 * {@code RESTRICT_REFERENCES}, which a stub, recording its calls, would violate, and which Oracle checks as a call
	 * runs anyway.
	 */
	private static final Set<String> KEPT_PRAGMAS = Set.of("EXCEPTION_INIT", "DEPRECATE", "SERIALLY_REUSABLE");

	/**
	 * The copy of {@code owner.name}, from {@code source}, its spec as the compiler saw it, after conditional
	 * compilation ({@code DBMS_PREPROCESSOR.GET_POST_PROCESSED_SOURCE}), starting {@code PACKAGE}; created in
	 * {@code schema} as {@code copy}, the name the code calls it by, which a public synonym may give it.
	 */
	public static OracleCopy of(String owner, String name, String source, String schema, String copy) {
		String original = source.strip().regionMatches(true, 0, "CREATE", 0, 6) ? source : "CREATE OR REPLACE " + source;
		String target = quoted(owner) + "." + quoted(name) + ".";
		String self = quoted(schema) + "." + quoted(copy);
		List<Obstacle> obstacles = new ArrayList<>();
		IslandSqlDocument document = IslandSqlDocument.parse(original);
		List<CreatePackageContext> packages = document.getAllContentsOfType(CreatePackageContext.class);
		if (packages.size() != 1) {
			return new OracleCopy("", "", List.of(new Obstacle(Kind.UNKNOWN, "its spec, which could not be parsed")));
		}
		CreatePackageContext pkg = packages.get(0);
		boolean invoker = document.getAllContentsOfType(InvokerRightsclauseContext.class).stream()
				.anyMatch(clause -> text(original, clause).toUpperCase(Locale.ROOT).contains("CURRENT_USER"));
		StringBuilder spec = new StringBuilder("CREATE OR REPLACE PACKAGE ").append(self)
				.append(invoker ? " AUTHID CURRENT_USER" : "").append(" AS\n");
		StringBuilder body = new StringBuilder("CREATE OR REPLACE PACKAGE BODY ").append(self).append(" AS\n");
		Set<String> exceptions = new LinkedHashSet<>();
		Set<String> coded = new LinkedHashSet<>();
		List<String> routines = new ArrayList<>();
		boolean seriallyReusable = false;
		for (ItemlistItemContext item : pkg.getRuleContexts(ItemlistItemContext.class)) {
			ParseTree child = item.getChildCount() > 0 ? item.getChild(0) : null;
			String text = text(original, item);
			if (child instanceof PragmaContext || PRAGMA_NAME.matcher(text).find()) {
				Matcher pragma = PRAGMA_NAME.matcher(text);
				String which = pragma.find() ? pragma.group(1).toUpperCase(Locale.ROOT) : "";
				if (which.equals("EXCEPTION_INIT")) {
					Matcher named = Pattern.compile("(?is)EXCEPTION_INIT\\s*\\(\\s*(\"[^\"]+\"|[\\w$#]+)").matcher(text);
					if (named.find()) {
						coded.add(named.group(1).toUpperCase(Locale.ROOT));
					}
				}
				if (which.equals("SERIALLY_REUSABLE")) {
					seriallyReusable = true;
				}
				if (KEPT_PRAGMAS.contains(which)) {
					spec.append("  ").append(text.strip()).append(text.strip().endsWith(";") ? "" : ";").append("\n");
				}
			} else if (child instanceof TypeDefinitionContext || child instanceof SubtypeDefinitionContext) {
				Matcher type = TYPE_NAME.matcher(text);
				if (!type.find()) {
					obstacles.add(new Obstacle(Kind.UNKNOWN, shortened(text)));
					continue;
				}
				spec.append("  SUBTYPE ").append(type.group(1)).append(" IS ").append(target).append(type.group(1))
						.append(";\n");
			} else if (child instanceof ItemDeclarationContext declaration) {
				ParseTree kind = declaration.getChildCount() > 0 ? declaration.getChild(0) : null;
				if (kind instanceof ConstantDeclarationContext) {
					Matcher constant = CONSTANT.matcher(text);
					if (!constant.find()) {
						obstacles.add(new Obstacle(Kind.UNKNOWN, shortened(text)));
						continue;
					}
					spec.append("  ").append(constant.group(1)).append(" CONSTANT ").append(constant.group(2))
							.append(" := ").append(target).append(constant.group(1)).append(";\n");
				} else if (kind instanceof VariableDeclarationContext variable && isException(original, variable)) {
					exceptions.add(firstWord(text));
					spec.append("  ").append(text.strip()).append("\n");
				} else {
					obstacles.add(new Obstacle(Kind.VARIABLE, upper(firstWord(text))));
				}
			} else if (child instanceof CursorDefinitionContext) {
				spec.append("  ").append(text.strip()).append("\n");
			} else if (child instanceof CursorDeclarationContext) {
				Matcher cursor = Pattern.compile("(?is)^\\s*CURSOR\\s+(\"[^\"]+\"|[\\w$#]+)").matcher(text);
				obstacles.add(new Obstacle(Kind.CURSOR, cursor.find() ? upper(cursor.group(1)) : shortened(text)));
			} else if (child instanceof FunctionDeclarationContext || child instanceof ProcedureDeclarationContext) {
				ParserRuleContext routine = (ParserRuleContext) child;
				String declaration = text(original, routine).strip();
				if (declaration.endsWith(";")) {
					declaration = declaration.substring(0, declaration.length() - 1).strip();
				}
				spec.append("  ").append(declaration).append(";\n");
				if (child instanceof FunctionDeclarationContext && PIPELINED.matcher(declaration).find()) {
					obstacles.add(new Obstacle(Kind.PIPELINED, upper(routineName(original, routine))));
					continue;
				}
				routines.add(declaration);
				body.append("  ").append(declaration).append(" IS\n  BEGIN\n    ")
						.append(child instanceof FunctionDeclarationContext ? "RETURN " : "").append(target)
						.append(routineName(original, routine)).append(arguments(routine)).append(";\n");
				body.append("  :handlers  END;\n");
			} else {
				obstacles.add(new Obstacle(Kind.UNKNOWN, shortened(text)));
			}
		}
		// an exception without a code, raised by Oracle's routine as its own, raised again as the copy's
		StringBuilder handlers = new StringBuilder();
		for (String exception : exceptions) {
			if (!coded.contains(exception.toUpperCase(Locale.ROOT))) {
				handlers.append(handlers.isEmpty() ? "  EXCEPTION\n" : "").append("    WHEN ").append(target)
						.append(exception).append(" THEN RAISE ").append(exception).append(";\n");
			}
		}
		spec.append("END;");
		String bodyText = body.toString().replace("  :handlers", handlers.toString());
		if (seriallyReusable) {
			bodyText = bodyText.replaceFirst(" AS\n", " AS\n  PRAGMA SERIALLY_REUSABLE;\n");
		}
		return new OracleCopy(spec.toString(), bodyText + "END;", obstacles);
	}

	/**
	 * This copy with {@code identifier}, which the spec names without its owner, as Oracle's own packages may, named
	 * {@code owner.identifier}, in the spec and the body alike: a name the copy, in another schema, would not resolve,
	 * as {@code PLS-00201} says.
	 */
	public OracleCopy qualifying(String identifier, String owner) {
		Pattern bare = Pattern.compile("(?i)(?<![.\\w$#\"])" + Pattern.quote(identifier) + "(?![\\w$#])");
		String replacement = Matcher.quoteReplacement(quoted(owner) + "." + identifier);
		return new OracleCopy(qualified(spec, bare, replacement), qualified(body, bare, replacement), obstacles);
	}

	/** {@code text} with {@code bare} replaced after its first line, which names the copy. */
	private static String qualified(String text, Pattern bare, String replacement) {
		int header = text.indexOf('\n') + 1;
		return text.substring(0, header) + bare.matcher(text.substring(header)).replaceAll(replacement);
	}

	private static boolean isException(String source, VariableDeclarationContext variable) {
		String text = text(source, variable).strip();
		return text.matches("(?is)^(\"[^\"]+\"|[\\w$#]+)\\s+EXCEPTION\\s*;?$");
	}

	/** The routine's name, as the spec writes it. */
	private static String routineName(String source, ParserRuleContext routine) {
		Matcher name = Pattern.compile("(?is)^\\s*(?:FUNCTION|PROCEDURE)\\s+(\"[^\"]+\"|[A-Za-z][\\w$#]*)")
				.matcher(text(source, routine));
		return name.find() ? name.group(1) : "";
	}

	/** {@code (p => p, q => q)}, the routine's parameters by name, or nothing for none. */
	private static String arguments(ParserRuleContext routine) {
		List<String> names = new ArrayList<>();
		collect(routine, names);
		if (names.isEmpty()) {
			return "";
		}
		StringBuilder call = new StringBuilder("(");
		for (int i = 0; i < names.size(); i++) {
			call.append(i == 0 ? "" : ", ").append(names.get(i)).append(" => ").append(names.get(i));
		}
		return call.append(")").toString();
	}

	private static void collect(ParseTree tree, List<String> names) {
		if (tree instanceof ParameterDeclarationContext parameter) {
			names.add(parameter.getStart().getText());
			return;
		}
		for (int i = 0; i < tree.getChildCount(); i++) {
			collect(tree.getChild(i), names);
		}
	}

	/** {@code name} as the dictionary has it: in capitals, unless it is quoted. */
	private static String upper(String name) {
		return name.startsWith("\"") ? name.replace("\"", "") : name.toUpperCase(Locale.ROOT);
	}

	private static String firstWord(String text) {
		return text.strip().split("\\s+", 2)[0];
	}

	private static String text(String source, ParserRuleContext context) {
		if (context.getStop() == null || context.getStop().getStopIndex() < context.getStart().getStartIndex()) {
			return "";
		}
		return source.substring(context.getStart().getStartIndex(), context.getStop().getStopIndex() + 1);
	}

	private static String shortened(String text) {
		String line = text.strip().replaceAll("\\s+", " ");
		return line.length() > 80 ? line.substring(0, 80) + "..." : line;
	}

	private static String quoted(String name) {
		return "\"" + name + "\"";
	}
}
