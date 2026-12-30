package io.github.rponte.penitent.mock.internal;

import java.util.ArrayList;
import java.util.List;

/**
 * Removes paths from a composite as the mocks' writers wrote it as JSON (#322, #707): {@code verify} compares a
 * recorded call, written whole, as it cannot know the matcher a later verify uses, with the value expected, written
 * by the function that leaves those paths out (see {@code MockSession.skipperOf}). Read at the text, not parsed: what
 * is kept is copied as it was written, a number beyond Oracle's {@code NUMBER} included, which a JSON parser reads
 * otherwise or not at all, so that both sides are the same text when their values are. The writers write no blank
 * between tokens, and so does this. A path is attribute names, {@code "*"} for each element of an array or each value
 * of an object an {@code INDEX BY} is written as; one that reaches no member, through a {@code null} or a missing one,
 * removes nothing.
 */
final class JsonStrip {

	private JsonStrip() {
	}

	/** {@code json} without what {@code paths} name; {@code json} itself when there are none. */
	static String stripped(String json, List<List<String>> paths) {
		if (paths.isEmpty()) {
			return json;
		}
		Reader reader = new Reader(json);
		StringBuilder out = new StringBuilder(json.length());
		reader.value(out, paths);
		return out.toString();
	}

	/**
	 * What {@code leftOut}, paths of attribute names, {@code "*"} for each element of a collection, names within the
	 * member or the elements {@code step} names: the rest of each path that starts with it.
	 */
	static List<List<String>> within(List<List<String>> leftOut, String step) {
		List<List<String>> rest = new ArrayList<>();
		for (List<String> path : leftOut) {
			if (path.size() > 1 && path.get(0).equals(step)) {
				rest.add(path.subList(1, path.size()));
			}
		}
		return rest;
	}

	/** A reader of the text, at {@code at}, which copies what it keeps into the output. */
	private static final class Reader {

		private final String text;
		private int at;

		Reader(String text) {
			this.text = text;
		}

		/** Copies the value at {@code at} into {@code out}, without what {@code paths} name within it. */
		void value(StringBuilder out, List<List<String>> paths) {
			char c = text.charAt(at);
			if (c == '{') {
				object(out, paths);
			} else if (c == '[') {
				array(out, paths);
			} else {
				int start = at;
				skipScalar();
				out.append(text, start, at);
			}
		}

		private void object(StringBuilder out, List<List<String>> paths) {
			at++;
			out.append('{');
			boolean first = true;
			while (text.charAt(at) != '}') {
				int keyStart = at;
				skipString();
				String key = (String) io.github.rponte.penitent.internal.convert.JsonCodec
						.document(text.substring(keyStart, at));
				String rawKey = text.substring(keyStart, at);
				at++; // ':'
				// a member of a record, named; or a value of an INDEX BY, at its key, which "*" names, as an element
				List<List<String>> within = new ArrayList<>(within(paths, key));
				within.addAll(within(paths, "*"));
				if (paths.contains(List.of(key))) {
					skipValue();
				} else {
					out.append(first ? "" : ",").append(rawKey).append(':');
					value(out, within);
					first = false;
				}
				if (text.charAt(at) == ',') {
					at++;
				}
			}
			at++;
			out.append('}');
		}

		private void array(StringBuilder out, List<List<String>> paths) {
			at++;
			out.append('[');
			List<List<String>> within = within(paths, "*");
			boolean first = true;
			while (text.charAt(at) != ']') {
				out.append(first ? "" : ",");
				value(out, within);
				first = false;
				if (text.charAt(at) == ',') {
					at++;
				}
			}
			at++;
			out.append(']');
		}

		private void skipValue() {
			char c = text.charAt(at);
			if (c == '{' || c == '[') {
				int depth = 0;
				do {
					char d = text.charAt(at);
					if (d == '"') {
						skipString();
						continue;
					}
					if (d == '{' || d == '[') {
						depth++;
					} else if (d == '}' || d == ']') {
						depth--;
					}
					at++;
				} while (depth > 0);
			} else {
				skipScalar();
			}
		}

		private void skipScalar() {
			if (text.charAt(at) == '"') {
				skipString();
				return;
			}
			while (at < text.length() && ",}]".indexOf(text.charAt(at)) < 0) {
				at++;
			}
		}

		private void skipString() {
			at++;
			while (text.charAt(at) != '"') {
				at += text.charAt(at) == '\\' ? 2 : 1;
			}
			at++;
		}
	}
}
