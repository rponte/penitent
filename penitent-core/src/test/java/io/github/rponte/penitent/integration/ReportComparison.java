package io.github.rponte.penitent.integration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Compares two of {@link DictionaryReport}'s tables, a baseline's, such as {@code main}'s, and this run's, so that a
 * plan hash or a number of queries that changed stands out, in bold, instead of being looked for among dozens of rows.
 * It reads the Markdown the report writes, so a report saved from an earlier run, or another branch, is the baseline as
 * it is.
 *
 * <p>A query is matched by its session, scenario and what it reads, not by its SQL_ID, which changes with its text: a
 * change to a query is what the comparison is for. Its cursors, such as the session's child cursors, are added up: the
 * time and buffer gets per execution, over all of them, and every plan hash they had.
 */
final class ReportComparison {

	/** Where the comparison starts, after which a report is not read: a compared report is a baseline too. */
	static final String TITLE = "Compared with the baseline";

	private ReportComparison() {
	}

	private record Scenario(String queries, String roundTrips, double p50, double p99) {
	}

	private record Query(Set<String> plans, long executions, double micros, double bufferGets) {

		Query plus(Query other) {
			Set<String> both = new LinkedHashSet<>(plans);
			both.addAll(other.plans);
			return new Query(both, executions + other.executions, micros + other.micros, bufferGets + other.bufferGets);
		}
	}

	private record Report(String header, String dictionary, Map<String, Scenario> scenarios,
			Map<String, Query> queries) {
	}

	static String compare(String baseline, String current) {
		Report before = parse(baseline);
		Report after = parse(current);
		List<String> scenarios = keys(after.scenarios(), before.scenarios());
		List<String> queries = keys(after.queries(), before.queries());
		int plans = 0;
		int counts = 0;

		StringBuilder scenarioRows = new StringBuilder();
		for (String key : scenarios) {
			Scenario b = before.scenarios().get(key);
			Scenario a = after.scenarios().get(key);
			if (b == null || a == null) {
				scenarioRows.append("| ").append(key).append(" | ").append(b == null ? "**new**" : "**gone**")
						.append(" | | | |\n");
				counts++;
				continue;
			}
			counts += b.queries().equals(a.queries()) && b.roundTrips().equals(a.roundTrips()) ? 0 : 1;
			scenarioRows.append(String.format(Locale.ROOT, "| %s | %s | %s | %s | %s |%n", key,
					same(b.queries(), a.queries()), same(b.roundTrips(), a.roundTrips()), change(b.p50(), a.p50(), "ms"),
					change(b.p99(), a.p99(), "ms")));
		}

		StringBuilder queryRows = new StringBuilder();
		for (String key : queries) {
			Query b = before.queries().get(key);
			Query a = after.queries().get(key);
			String planHashes = b == null ? "**new: " + String.join(", ", a.plans()) + "**"
					: a == null ? "**gone: " + String.join(", ", b.plans()) + "**"
							: same(String.join(", ", b.plans()), String.join(", ", a.plans()));
			plans += planHashes.startsWith("**") ? 1 : 0;
			queryRows.append(String.format(Locale.ROOT, "| %s | %s | %s | %s |%n", key, planHashes,
					b == null || a == null ? "" : change(b.micros() / b.executions(), a.micros() / a.executions(), "µs"),
					b == null || a == null ? ""
							: change(b.bufferGets() / b.executions(), a.bufferGets() / a.executions(), "")));
		}

		StringBuilder out = new StringBuilder(TITLE).append(", before → after\n\n");
		out.append("- Before: ").append(before.header()).append('\n');
		out.append("- After: ").append(after.header()).append("\n\n");
		if (!Objects.equals(before.dictionary(), after.dictionary())) {
			out.append("The dictionaries differ (").append(before.dictionary()).append(" before, ")
					.append(after.dictionary()).append(" after), and a plan may change for that alone.\n\n");
		}
		out.append(String.format(Locale.ROOT,
				"%s, %s. Time varies with the machine: compare it only between runs on the same one.%n%n",
				plans == 1 ? "1 query's plan changed" : plans + " queries' plans changed",
				counts == 1 ? "1 scenario's queries or round trips" : counts + " scenarios' queries or round trips"));
		out.append("| Session | Scenario | Queries | Round trips | p50 | p99 |\n|---|---|---|---|---|---|\n");
		out.append(scenarioRows);
		out.append("\nFrom the shared pool, per execution:\n\n");
		out.append("| Session | Scenario | Query | Plan hash | Time | Buffer gets |\n|---|---|---|---|---|---|\n");
		out.append(queryRows);
		return out.toString();
	}

	private static Report parse(String markdown) {
		String header = "";
		String dictionary = null;
		Map<String, Scenario> scenarios = new LinkedHashMap<>();
		Map<String, Query> queries = new LinkedHashMap<>();
		for (String line : markdown.lines().toList()) {
			if (line.startsWith(TITLE)) {
				break;
			}
			if (header.isEmpty()) {
				header = line;
			} else if (line.startsWith("Dictionary: ")) {
				dictionary = line.substring("Dictionary: ".length()).split(";")[0];
			} else if (line.startsWith("| ") && !line.startsWith("| Session |")) {
				String[] cells = line.substring(1, line.lastIndexOf('|')).split("\\|");
				for (int i = 0; i < cells.length; i++) {
					cells[i] = cells[i].trim();
				}
				if (cells.length == 7) {
					scenarios.put(cells[0] + " | " + cells[1],
							new Scenario(cells[2], cells[3], number(cells[4]), number(cells[6])));
				} else if (cells.length == 9) {
					long executions = Long.parseLong(cells[5]);
					Query query = new Query(new LinkedHashSet<>(List.of(cells[4])), executions,
							number(cells[7]) * executions, number(cells[8]) * executions);
					queries.merge(cells[0] + " | " + cells[1] + " | " + cells[2], query, Query::plus);
				}
			}
		}
		if (scenarios.isEmpty()) {
			throw new IllegalArgumentException("not a DictionaryReport's table: no scenario in it");
		}
		return new Report(header, dictionary, scenarios, queries);
	}

	/** This run's keys in its order, then those only the baseline has. */
	private static List<String> keys(Map<String, ?> after, Map<String, ?> before) {
		Set<String> keys = new LinkedHashSet<>(after.keySet());
		keys.addAll(before.keySet());
		return new ArrayList<>(keys);
	}

	private static String same(String before, String after) {
		return before.equals(after) ? after : "**" + before + " → " + after + "**";
	}

	private static String change(double before, double after, String unit) {
		String suffix = unit.isEmpty() ? "" : " " + unit;
		String digits = unit.equals("ms") ? "%.1f" : "%.0f";
		String values = String.format(Locale.ROOT, digits + " → " + digits + suffix, before, after);
		return before == 0 ? values : values + String.format(Locale.ROOT, " (%+d%%)", Math.round((after - before) / before * 100));
	}

	private static double number(String cell) {
		return Double.parseDouble(cell.replaceAll("[^0-9.]", ""));
	}
}
