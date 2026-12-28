package com.example.shop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The README's table of grants is what the database granted {@code SHOP}, no more and no less: what a DBA is asked
 * for. The table's first column holds each grant in backticks, as {@code CREATE SESSION},
 * {@code EXECUTE ON SYS.DBMS_ALERT} or {@code QUOTA UNLIMITED ON USERS}.
 */
@DemoTest
@DisplayName("The README lists the grants SHOP has")
class ReadmeGrantsTest {

	/** A row of the table of grants: its first cell, in backticks. */
	private static final Pattern ROW = Pattern.compile("^\\| `([^`]+)` \\|");

	@Autowired JdbcTemplate jdbc;

	@Test
	@DisplayName("the table of grants is what the database granted")
	void lists_every_grant_and_nothing_else() throws IOException {
		// arrange
		Set<String> granted = new HashSet<>();
		granted.addAll(jdbc.queryForList("SELECT privilege FROM user_sys_privs", String.class));
		granted.addAll(jdbc.queryForList("SELECT granted_role FROM user_role_privs", String.class));
		// less what Oracle grants the owner of a queue table of several consumers, as it creates it, which the README
		// names apart: the view of its buffered messages is numbered by the database
		granted.addAll(jdbc.queryForList(
				"SELECT privilege || ' ON ' || owner || '.' || table_name FROM user_tab_privs WHERE grantee = USER"
						+ " AND NOT (owner = 'SYS' AND (table_name IN ('DBMS_AQ_BQVIEW', 'AQ$_UNFLUSHED_DEQUEUES')"
						+ " OR REGEXP_LIKE(table_name, '^QT[0-9]+_BUFFER$')))",
				String.class));
		granted.addAll(jdbc.queryForList(
				"SELECT 'QUOTA ' || CASE max_bytes WHEN -1 THEN 'UNLIMITED' ELSE TO_CHAR(max_bytes) END"
						+ " || ' ON ' || tablespace_name FROM user_ts_quotas",
				String.class));

		// act
		Set<String> listed = grantsInReadme();

		// assert
		assertThat(listed).containsExactlyInAnyOrderElementsOf(granted);
	}

	private static Set<String> grantsInReadme() throws IOException {
		List<String> lines = Files.readAllLines(Path.of("README.md"), StandardCharsets.UTF_8);
		int start = lines.indexOf("## Grants");
		assertThat(start).as("the README's section ## Grants").isNotNegative();
		Set<String> grants = new HashSet<>();
		for (String line : lines.subList(start + 1, lines.size())) {
			if (line.startsWith("## ")) {
				break;
			}
			Matcher row = ROW.matcher(line);
			if (row.find()) {
				grants.add(row.group(1));
			}
		}
		return grants;
	}
}
