package io.github.rponte.penitent.internal.metadata;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where a block reaches into an output's placeholder with a field, an attribute or an element, as in {@code :v.origin}
 * or {@code :v(1)} (#370). Oracle does not carry such a reach back: written, the output comes back {@code null}, or
 * the write fails ({@code ORA-06530}, {@code ORA-06531}); read, it fails ({@code ORA-17021}). The PL/SQL Language
 * Reference names a placeholder, {@code :host_variable}, as a target of an assignment whole, and a field or an element
 * only of a variable.
 *
 * <p>Two reaches do work, measured, and stay allowed: a method called as a statement of its own, as in
 * {@code :v.extend;} or {@code :v.names.extend;}, a collection's or a member procedure; and a field of an element, as in
 * {@code :v(1).street := ...}.
 *
 * <p>Read from the block's text as Oracle reads it, past comments, literals and blanks, and never rewritten: a quoted
 * identifier is a field's name, and a comment or a blank may stand between the parts, as in {@code :v . origin}.
 */
final class OutputReach {

	/** What may come before a statement: the end of another, or a keyword that opens a list of them, or a label. */
	private static final Set<String> STATEMENT_START = Set.of(";", ">>", "BEGIN", "THEN", "ELSE", "LOOP");

	private static final Pattern TOKEN = Pattern.compile(
			"(?<placeholder>:[A-Za-z_][A-Za-z0-9_]*)"
					+ "|(?<word>[A-Za-z][A-Za-z0-9_$#]*)"
					+ "|(?<number>[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?[fFdD]?)"
					+ "|(?<symbol>:=|\\.\\.|<<|>>|=>|\\S)"
					+ "|\\s+");

	private enum Kind {
		PLACEHOLDER, NAME, DOT, OPEN, CLOSE, OTHER
	}

	/** A token, and whether a blank, or a comment, came before it. */
	private record Token(Kind kind, String text, boolean blankBefore) {

		boolean is(String what) {
			return text.equalsIgnoreCase(what);
		}
	}

	private OutputReach() {
	}

	/**
	 * The first reach into an output that Oracle does not carry back, as written but without its blanks and comments, as
	 * in {@code :v.origin}, or nothing if there is none.
	 */
	static Optional<String> of(String block, Predicate<String> isOutput) {
		List<Token> tokens = tokensOf(block);
		for (int i = 0; i < tokens.size(); i++) {
			Token token = tokens.get(i);
			if (token.kind() != Kind.PLACEHOLDER || !isOutput.test(token.text().substring(1))) {
				continue;
			}
			int end = selectorsEnd(tokens, i + 1);
			if (end == i + 1 || isCallOfItsOwn(tokens, i, end) || isFieldOfAnElement(tokens, i, end)) {
				continue;
			}
			return Optional.of(shown(tokens, i, end));
		}
		return Optional.empty();
	}

	/** The reach as written: no blank between its selectors, and those of its indexes kept, as one. */
	private static String shown(List<Token> tokens, int from, int end) {
		StringBuilder shown = new StringBuilder();
		int depth = 0;
		for (int t = from; t < end; t++) {
			Token token = tokens.get(t);
			if (depth > 0 && token.blankBefore() && tokens.get(t - 1).kind() != Kind.OPEN
					&& token.kind() != Kind.CLOSE) {
				shown.append(' ');
			}
			shown.append(token.text());
			depth += token.kind() == Kind.OPEN ? 1 : token.kind() == Kind.CLOSE ? -1 : 0;
		}
		return shown.toString();
	}

	/** Where the selectors after a placeholder end: each a {@code .name}, or a {@code (...)} however deep. */
	private static int selectorsEnd(List<Token> tokens, int from) {
		int at = from;
		while (at < tokens.size()) {
			Token token = tokens.get(at);
			if (token.kind() == Kind.DOT && at + 1 < tokens.size() && tokens.get(at + 1).kind() == Kind.NAME) {
				at += 2;
			} else if (token.kind() == Kind.OPEN) {
				int depth = 0;
				do {
					Kind kind = tokens.get(at).kind();
					depth += kind == Kind.OPEN ? 1 : kind == Kind.CLOSE ? -1 : 0;
					at++;
				} while (depth > 0 && at < tokens.size());
			} else {
				break;
			}
		}
		return at;
	}

	/**
	 * A method called as a statement of its own, as in {@code :v.extend;}, {@code :v.delete(1);} or
	 * {@code :v.names.extend;}: what comes before is the start of a statement, a {@code ;} comes after, and the last
	 * selector is a name, with its arguments or without.
	 */
	private static boolean isCallOfItsOwn(List<Token> tokens, int placeholder, int end) {
		boolean startsStatement = placeholder == 0
				|| STATEMENT_START.contains(tokens.get(placeholder - 1).text().toUpperCase(Locale.ROOT));
		boolean endsStatement = end < tokens.size() && tokens.get(end).is(";");
		if (!startsStatement || !endsStatement) {
			return false;
		}
		int last = end - 1;
		if (tokens.get(last).kind() == Kind.CLOSE) {
			last = openingOf(tokens, last) - 1;
		}
		return last > placeholder && tokens.get(last).kind() == Kind.NAME && tokens.get(last - 1).kind() == Kind.DOT;
	}

	/** A field of an element, as in {@code :v(1).street}: an element first, then a field of it, which Oracle carries back. */
	private static boolean isFieldOfAnElement(List<Token> tokens, int placeholder, int end) {
		if (tokens.get(placeholder + 1).kind() != Kind.OPEN) {
			return false;
		}
		for (int t = placeholder + 1; t < end; t++) {
			if (tokens.get(t).kind() == Kind.CLOSE && t + 1 < end && tokens.get(t + 1).kind() == Kind.DOT
					&& openingOf(tokens, t) == placeholder + 1) {
				return true;
			}
		}
		return false;
	}

	/** The {@code (} a {@code )} closes. */
	private static int openingOf(List<Token> tokens, int close) {
		int depth = 0;
		for (int t = close; t >= 0; t--) {
			Kind kind = tokens.get(t).kind();
			depth += kind == Kind.CLOSE ? 1 : kind == Kind.OPEN ? -1 : 0;
			if (depth == 0) {
				return t;
			}
		}
		return 0;
	}

	/**
	 * The block's tokens. A comment is left out, as a blank; a literal is a token of its own, which holds no placeholder;
	 * and a quoted identifier is a name, as Oracle reads it. Each token knows whether a blank came before it, to show a
	 * reach's index as written, as in {@code :v(i + 1)}.
	 */
	private static List<Token> tokensOf(String block) {
		List<Token> tokens = new ArrayList<>();
		Matcher notCode = BlockMetadata.NOT_CODE.matcher(block);
		int end = 0;
		boolean blank = false;
		while (notCode.find()) {
			blank = codeTokens(block.substring(end, notCode.start()), tokens, blank);
			String skipped = notCode.group();
			if (skipped.startsWith("--") || skipped.startsWith("/*")) {
				blank = true;
			} else {
				tokens.add(new Token(skipped.startsWith("\"") ? Kind.NAME : Kind.OTHER, skipped, blank));
				blank = false;
			}
			end = notCode.end();
		}
		codeTokens(block.substring(end), tokens, blank);
		return tokens;
	}

	/** The tokens of a stretch of code; whether it ends in a blank. */
	private static boolean codeTokens(String code, List<Token> tokens, boolean blankBefore) {
		Matcher matcher = TOKEN.matcher(code);
		boolean blank = blankBefore;
		while (matcher.find()) {
			Kind kind;
			if (matcher.group("placeholder") != null) {
				kind = Kind.PLACEHOLDER;
			} else if (matcher.group("word") != null) {
				kind = Kind.NAME;
			} else if (matcher.group("symbol") != null) {
				kind = switch (matcher.group()) {
					case "." -> Kind.DOT;
					case "(" -> Kind.OPEN;
					case ")" -> Kind.CLOSE;
					default -> Kind.OTHER;
				};
			} else if (matcher.group("number") != null) {
				kind = Kind.OTHER;
			} else {
				blank = true;
				continue;
			}
			tokens.add(new Token(kind, matcher.group(), blank));
			blank = false;
		}
		return blank;
	}
}
