package io.github.rponte.penitent.integration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The dictionary queries a user parsed, as the shared pool holds them (#262): each cursor's plan, executions, time and
 * buffer gets, read from {@code V$SQL} on an administrator's connection, since {@code EXPLAIN PLAN} on the dictionary's
 * views needs privileges a regular user lacks ({@code ORA-01039}). The counters only grow, so what an action cost is
 * the difference between a {@link #snapshot()} before it and one after.
 */
final class SharedPool {

	/** One cursor: a child of a statement, with its plan. */
	record Cursor(String sqlId, int child) {
	}

	/** What a cursor cost so far, or between two snapshots. */
	record Stats(String sql, long planHash, long executions, long rows, long micros, long bufferGets, long diskReads) {

		Stats minus(Stats before) {
			return before == null ? this
					: new Stats(sql, planHash, executions - before.executions, rows - before.rows,
							micros - before.micros, bufferGets - before.bufferGets, diskReads - before.diskReads);
		}
	}

	private final Connection admin;
	private final String user;

	/**
	 * @param admin an administrator's connection
	 * @param user  the user whose queries are read, as it parsed them
	 */
	SharedPool(Connection admin, String user) {
		this.admin = admin;
		this.user = user;
	}

	/** The user's dictionary queries in the shared pool now. */
	Map<Cursor, Stats> snapshot() throws SQLException {
		Map<Cursor, Stats> cursors = new LinkedHashMap<>();
		try (PreparedStatement statement = admin.prepareStatement("""
				select sql_id, child_number, plan_hash_value, executions, rows_processed, elapsed_time, buffer_gets, disk_reads,
				       dbms_lob.substr(sql_fulltext, 4000, 1) as sql
				  from v$sql
				 where parsing_schema_name = ?
				   and (lower(sql_text) like '%all\\_%' escape '\\' or lower(sql_text) like '%sys\\_context%' escape '\\'
				        or lower(sql_text) like '%dbms\\_utility%' escape '\\')
				   and lower(sql_text) not like '%userenv'', ''sid''%'""")) {
			statement.setString(1, user);
			try (ResultSet rs = statement.executeQuery()) {
				while (rs.next()) {
					cursors.put(new Cursor(rs.getString("sql_id"), rs.getInt("child_number")),
							new Stats(rs.getString("sql").replaceAll("\\s+", " ").trim(), rs.getLong("plan_hash_value"),
									rs.getLong("executions"), rs.getLong("rows_processed"), rs.getLong("elapsed_time"),
									rs.getLong("buffer_gets"), rs.getLong("disk_reads")));
				}
			}
		}
		return cursors;
	}

	/** What ran between two snapshots: the cursors executed since {@code before}, with what they cost since. */
	static Map<Cursor, Stats> since(Map<Cursor, Stats> before, Map<Cursor, Stats> after) {
		Map<Cursor, Stats> ran = new LinkedHashMap<>();
		after.forEach((cursor, stats) -> {
			Stats delta = stats.minus(before.get(cursor));
			if (delta.executions() > 0) {
				ran.put(cursor, delta);
			}
		});
		return ran;
	}

	/** The cursor's plan, as {@code DBMS_XPLAN.DISPLAY_CURSOR} shows it, with the predicates. */
	List<String> plan(Cursor cursor) throws SQLException {
		List<String> lines = new ArrayList<>();
		try (PreparedStatement statement = admin.prepareStatement(
				"select plan_table_output from table(dbms_xplan.display_cursor(?, ?, 'TYPICAL'))")) {
			statement.setString(1, cursor.sqlId());
			statement.setInt(2, cursor.child());
			try (ResultSet rs = statement.executeQuery()) {
				while (rs.next()) {
					lines.add(rs.getString(1));
				}
			}
		}
		return lines;
	}
}
