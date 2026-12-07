package io.github.rponte.penitent.internal.metadata;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import io.github.rponte.penitent.internal.metadata.BlockTokens.Kind;
import io.github.rponte.penitent.internal.metadata.BlockTokens.Token;

/**
 * Where a block writes into an input's placeholder, as in {@code :x := 5} (#372). An input is bound {@code IN} only,
 * and each occurrence of {@code :x} is a bind of its own: what the block writes reaches neither the caller nor a later
 * {@code :x}, which reads the value sent. Measured, on 26ai and 19c, with drivers 23 and 19, and in plain JDBC too: an
 * assignment, whole or to a field or an element, an {@code INTO} target, of a {@code SELECT}, a {@code FETCH}, a
 * {@code RETURNING} or an {@code EXECUTE IMMEDIATE}, and a {@code USING OUT} bind; a field or an element written failed
 * with {@code ORA-06530} or {@code ORA-06531} instead.
 *
 * <p>Only what is a write for certain is refused. An input handed to a routine, or to a method called as a statement of
 * its own, may only feed it, an {@code IN OUT} argument too, and which it is would take the routine's signature: those
 * are allowed. So is {@code USING IN OUT}, which feeds the dynamic statement.
 */
final class InputWrite {

	private InputWrite() {
	}

	/**
	 * The first write into an input, as written but without its blanks and comments: {@code :x :=}, {@code into :x} or
	 * {@code out :x}; or nothing if there is none.
	 */
	static Optional<String> of(String block, Predicate<String> isInput) {
		List<Token> tokens = BlockTokens.tokensOf(block);
		Set<Integer> targets = intoTargets(tokens);
		for (int i = 0; i < tokens.size(); i++) {
			Token token = tokens.get(i);
			if (token.kind() != Kind.PLACEHOLDER || !isInput.test(token.text().substring(1))) {
				continue;
			}
			int end = BlockTokens.selectorsEnd(tokens, i + 1);
			String shown = BlockTokens.shown(tokens, i, end);
			if (end < tokens.size() && tokens.get(end).is(":=")) {
				return Optional.of(shown + " :=");
			}
			if (targets.contains(i)) {
				return Optional.of("into " + shown);
			}
			if (i > 0 && tokens.get(i - 1).is("OUT") && (i < 2 || !tokens.get(i - 2).is("IN"))) {
				return Optional.of("out " + shown);
			}
		}
		return Optional.empty();
	}

	/**
	 * The placeholders that are targets of an {@code INTO}, by their token's index: the list after it, each a variable
	 * or a placeholder with its selectors, separated by commas. After {@code INSERT INTO} or {@code MERGE INTO}, a table
	 * comes, which is no placeholder, and its columns, which the selectors take in.
	 */
	private static Set<Integer> intoTargets(List<Token> tokens) {
		Set<Integer> targets = new HashSet<>();
		for (int i = 0; i < tokens.size(); i++) {
			if (tokens.get(i).kind() != Kind.NAME || !tokens.get(i).is("INTO")) {
				continue;
			}
			int at = i + 1;
			while (at < tokens.size()) {
				Kind kind = tokens.get(at).kind();
				if (kind != Kind.PLACEHOLDER && kind != Kind.NAME) {
					break;
				}
				if (kind == Kind.PLACEHOLDER) {
					targets.add(at);
				}
				at = BlockTokens.selectorsEnd(tokens, at + 1);
				if (at >= tokens.size() || !tokens.get(at).is(",")) {
					break;
				}
				at++;
			}
		}
		return targets;
	}
}
