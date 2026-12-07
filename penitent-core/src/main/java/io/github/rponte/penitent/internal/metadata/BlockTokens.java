package io.github.rponte.penitent.internal.metadata;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A block's text as Oracle reads it, in tokens: past comments and blanks, a literal a token of its own, which holds no
 * placeholder, and a quoted identifier a name. What tells where a block reaches into a placeholder or writes into one
 * (#370, #372), without rewriting it.
 */
final class BlockTokens {

	private static final Pattern TOKEN = Pattern.compile(
			"(?<placeholder>:[A-Za-z_][A-Za-z0-9_]*)"
					+ "|(?<word>[A-Za-z][A-Za-z0-9_$#]*)"
					+ "|(?<number>[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?[fFdD]?)"
					+ "|(?<symbol>:=|\\.\\.|<<|>>|=>|\\S)"
					+ "|\\s+");

	enum Kind {
		PLACEHOLDER, NAME, DOT, OPEN, CLOSE, OTHER
	}

	/** A token, and whether a blank, or a comment, came before it. */
	record Token(Kind kind, String text, boolean blankBefore) {

		boolean is(String what) {
			return text.equalsIgnoreCase(what);
		}
	}

	/** The reach as written: no blank between its selectors, and those of its indexes kept, as one. */
	static String shown(List<Token> tokens, int from, int end) {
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
	static int selectorsEnd(List<Token> tokens, int from) {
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

	/** The {@code (} a {@code )} closes. */
	static int openingOf(List<Token> tokens, int close) {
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
	static List<Token> tokensOf(String block) {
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

	private BlockTokens() {
	}
}
