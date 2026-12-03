package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ReportComparisonTest {

	private static final String MAIN = """
			Oracle 21.3.0.0.0 (gvenzl/oracle-xe:21-slim-faststart), driver 23, 100 runs each

			Dictionary: 2000 packages and 500 stand-alone functions in ERP_APP, 500 packages in ERP_OTHER; built in 275 s

			| Session | Scenario | Queries | Round trips | p50 | p90 | p99 |
			|---|---|---|---|---|---|---|
			| binary | first call, scalar | 2 | 3 | 2.5 ms | 3.5 ms | 5.0 ms |
			| linguistic | first call, 3 overloads | 3 | 4 | 4.0 ms | 4.5 ms | 8.0 ms |

			From the shared pool, per execution:

			| Session | Scenario | Query | SQL_ID | Plan hash | Executions | Rows | Time | Buffer gets |
			|---|---|---|---|---|---|---|---|---|
			| binary | first call, scalar | all_arguments | a1m53jqsdf424 | 2539777291 | 101 | 83 | 900 µs | 38 |
			| linguistic | first call, 3 overloads | all_plsql_type_attrs | 3b2p8vc3wjvxy #2 | 638957102 | 1 | 3 | 100000 µs | 200 |
			| linguistic | first call, 3 overloads | all_plsql_type_attrs | 3b2p8vc3wjvxy #3 | 638957102 | 99 | 3 | 1000 µs | 100 |
			""";

	@Test
	void the_same_report_changes_nothing() {
		String comparison = ReportComparison.compare(MAIN, MAIN);

		assertThat(comparison).contains("0 queries' plans changed, 0 scenarios' queries or round trips.")
				.doesNotContain("**").doesNotContain("The dictionaries differ")
				.contains("| binary | first call, scalar | 2 | 3 | 2.5 → 2.5 ms (+0%) | 5.0 → 5.0 ms (+0%) |")
				// the child cursors add up: (100,000 + 99 × 1,000) µs and (200 + 99 × 100) gets over 100 executions
				.contains("| linguistic | first call, 3 overloads | all_plsql_type_attrs | 638957102 | 1990 → 1990 µs (+0%)"
						+ " | 101 → 101 (+0%) |");
	}

	@Test
	void a_plan_hash_and_a_query_that_changed_stand_out() {
		String branch = MAIN.replace("| 2 | 3 | 2.5 ms", "| 3 | 4 | 3.0 ms")
				.replace("all_arguments | a1m53jqsdf424 |", "all_arguments | 7w5uxmmnfapc5 |")
				.replace("#3 | 638957102", "#3 | 1903509489");

		String comparison = ReportComparison.compare(MAIN, branch);

		assertThat(comparison).contains("1 query's plan changed, 1 scenario's queries or round trips.")
				.contains("| binary | first call, scalar | **2 → 3** | **3 → 4** | 2.5 → 3.0 ms (+20%) |")
				// another SQL_ID, for another text, is still the same query
				.contains("| binary | first call, scalar | all_arguments | 2539777291 |")
				.contains("| all_plsql_type_attrs | **638957102 → 638957102, 1903509489** |");
	}

	@Test
	void a_query_only_one_side_sent_is_new_or_gone() {
		String branch = MAIN.lines().filter(line -> !line.contains("all_arguments"))
				.reduce("", (a, b) -> a + b + "\n");

		assertThat(ReportComparison.compare(MAIN, branch)).contains("1 query's plan changed")
				.contains("| binary | first call, scalar | all_arguments | **gone: 2539777291** |  |  |");
		assertThat(ReportComparison.compare(branch, MAIN))
				.contains("| binary | first call, scalar | all_arguments | **new: 2539777291** |  |  |");
	}

	@Test
	void a_compared_report_is_a_baseline_too_and_another_size_is_said() {
		String compared = MAIN + "\n" + ReportComparison.compare(MAIN, MAIN);
		String smaller = MAIN.replace("Dictionary: 2000 packages", "Dictionary: 500 packages");

		assertThat(ReportComparison.compare(compared, smaller)).contains("0 queries' plans changed")
				.contains("The dictionaries differ (2000 packages and 500 stand-alone functions in ERP_APP, 500 packages in "
						+ "ERP_OTHER before, 500 packages and 500 stand-alone functions in ERP_APP, 500 packages in "
						+ "ERP_OTHER after), and a plan may change for that alone.");
	}

	@Test
	void anything_else_is_refused() {
		assertThatThrownBy(() -> ReportComparison.compare("# a README\n", MAIN))
				.isInstanceOf(IllegalArgumentException.class).hasMessage("not a DictionaryReport's table: no scenario in it");
	}
}
