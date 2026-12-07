package io.github.rponte.penitent.internal.metadata;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import io.github.rponte.penitent.internal.metadata.BlockTokens.Kind;
import io.github.rponte.penitent.internal.metadata.BlockTokens.Token;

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

	private OutputReach() {
	}

	/**
	 * The first reach into an output that Oracle does not carry back, as written but without its blanks and comments, as
	 * in {@code :v.origin}, or nothing if there is none.
	 */
	static Optional<String> of(String block, Predicate<String> isOutput) {
		List<Token> tokens = BlockTokens.tokensOf(block);
		for (int i = 0; i < tokens.size(); i++) {
			Token token = tokens.get(i);
			if (token.kind() != Kind.PLACEHOLDER || !isOutput.test(token.text().substring(1))) {
				continue;
			}
			int end = BlockTokens.selectorsEnd(tokens, i + 1);
			if (end == i + 1 || isCallOfItsOwn(tokens, i, end) || isFieldOfAnElement(tokens, i, end)) {
				continue;
			}
			return Optional.of(BlockTokens.shown(tokens, i, end));
		}
		return Optional.empty();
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
			last = BlockTokens.openingOf(tokens, last) - 1;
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
					&& BlockTokens.openingOf(tokens, t) == placeholder + 1) {
				return true;
			}
		}
		return false;
	}

}
