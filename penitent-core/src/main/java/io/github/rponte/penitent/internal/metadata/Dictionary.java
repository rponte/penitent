package io.github.rponte.penitent.internal.metadata;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.rponte.penitent.exception.PlsqlFailure;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.CompositeType;
import io.github.rponte.penitent.internal.dialect.DictionaryQueries;
import io.github.rponte.penitent.internal.dialect.Session;
import io.github.rponte.penitent.internal.binding.OracleArrays;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * Dictionary queries, on the connection of the call in progress.
 *
 * <p>Always on that one, never on another connection from the pool: holding one connection while
 * asking for a second can deadlock with a small pool, and the dictionary must be the one seen by the
 * same session, which has the same edition and the same {@code current_schema} as the call.
 */
public final class Dictionary {

	@FunctionalInterface
	private interface RowMapper<T> {
		T map(ResultSet rs, int rowNum) throws SQLException;
	}

	/**
	 * A database failure crossing code that cannot declare {@link SQLException}, such as the caches'
	 * {@code computeIfAbsent}. The handler translates it, at the edge of the call.
	 */
	public static final class SqlFailure extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final String sql;
		private final PlsqlFailure.Phase phase;

		public SqlFailure(String sql, SQLException cause, PlsqlFailure.Phase phase) {
			super(cause);
			this.sql = sql;
			this.phase = phase;
		}

		public PlsqlFailure failure() {
			return new PlsqlFailure(sql, (SQLException) getCause(), phase);
		}
	}

	/**
	 * The rows a dictionary query brings in each round trip (#169). The driver's default, 10, costs one more round
	 * trip for each further 10 rows, as an overloaded routine's parameters have. The rows are small, a few names and
	 * types, and a query's result lives only while it is read, so 100 costs little memory, and fixed: no setting,
	 * since nothing about the application changes what fits.
	 */
	private static final int FETCH_SIZE = 100;

	private final Connection connection;
	/** Whether a name that did not resolve is followed through {@code ALL_SYNONYMS}: {@code FOLLOW_SYNONYMS_ON_ERROR}. */
	private final boolean followSynonyms;

	public Dictionary(Connection connection) {
		this(connection, true);
	}

	public Dictionary(Connection connection, boolean followSynonyms) {
		this.connection = connection;
		this.followSynonyms = followSynonyms;
	}

	/**
	 * The packages whose arguments may name the columns of another package's cursor, besides that package's own, before
	 * 19c, where the dictionary names them {@code ATTR_1}, {@code ATTR_2}... (#382): a package that takes a cursor's
	 * {@code %ROWTYPE} of another, as the proxy calling it reads it.
	 */
	private final Set<ObjectName> namers = new LinkedHashSet<>();

	/**
	 * Lets the arguments of {@code packageName}'s routines name the columns of a cursor of another package, of exactly
	 * their types, as {@code ALL_ARGUMENTS} lists an argument of one with its fields, by their names (#382).
	 */
	public Dictionary namedAlsoBy(String owner, String packageName) {
		if (owner != null && packageName != null) {
			namers.add(new ObjectName(owner, packageName));
		}
		return this;
	}

	/** Whether {@link #synonymBehind} reads {@code ALL_SYNONYMS}, as {@code FOLLOW_SYNONYMS_ON_ERROR} says (#394). */
	public boolean followsSynonyms() {
		return followSynonyms;
	}

	/**
	 * What ends the error of a name that did not resolve, when synonyms are not followed: how to have Penitent say
	 * where a synonym points, since no query told a typo from a synonym (#394). Nothing when they are followed.
	 */
	public String unresolvedHint() {
		return followSynonyms ? "" : HINT;
	}

	private static final String HINT = ". If it is a synonym, enable PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR"
			+ " (penitent.features.follow-synonyms-on-error) to have Penitent say where it points";

	private <T> List<T> query(String sql, RowMapper<T> mapper, Object... parameters) {
		try (PreparedStatement statement = connection.prepareStatement(sql)) {
			statement.setFetchSize(FETCH_SIZE);
			for (int i = 0; i < parameters.length; i++) {
				statement.setObject(i + 1, parameters[i]);
			}
			try (ResultSet rs = statement.executeQuery()) {
				List<T> rows = new ArrayList<>();
				while (rs.next()) {
					rows.add(mapper.map(rs, rows.size()));
				}
				return rows;
			}
		} catch (SQLException e) {
			throw new SqlFailure(sql, e, PlsqlFailure.Phase.DICTIONARY);
		} catch (io.github.rponte.penitent.internal.driver.DriverFailure e) {
			throw e.ofCall("reading the dictionary", sql, PlsqlFailure.Phase.DICTIONARY);
		}
	}

	/**
	 * {@code select}'s rows, read with {@code NLS_COMP} and {@code NLS_SORT} in binary, in a block that puts the
	 * session's own values back, after the cursor is opened and when opening it fails, as {@link #synonymRowsInBinary}
	 * reads {@code ALL_SYNONYMS} (#415, #430). The cursor compares in binary when its rows are read after, measured
	 * on Oracle 12.2, where the documentation does not say. {@code ALTER SESSION} commits nothing. Each {@code ?} of
	 * {@code select} takes one of {@code parameters}, as text.
	 */
	private <T> List<T> queryInBinary(String select, RowMapper<T> mapper, String... parameters) {
		StringBuilder declared = new StringBuilder();
		String bound = select;
		for (int i = 1; i <= parameters.length; i++) {
			declared.append("  p").append(i).append(" varchar2(4000) := ?;\n");
			bound = bound.replaceFirst("\\?", "p" + i);
		}
		String sql = """
				declare
				:declared  comp varchar2(64);
				  sort varchar2(64);
				  procedure restore is
				  begin
				    execute immediate 'alter session set nls_comp = ' || dbms_assert.simple_sql_name(comp)
				      || ' nls_sort = ' || dbms_assert.simple_sql_name(sort);
				  end;
				begin
				  select max(decode(parameter, 'NLS_COMP', value)), max(decode(parameter, 'NLS_SORT', value))
				    into comp, sort from nls_session_parameters where parameter in ('NLS_COMP', 'NLS_SORT');
				  execute immediate 'alter session set nls_comp = binary nls_sort = binary';
				  begin
				    open ? for
				:select;
				  exception when others then
				    restore;
				    raise;
				  end;
				  restore;
				end;""".replace(":declared", declared).replace(":select", bound);
		try (CallableStatement statement = connection.prepareCall(sql)) {
			for (int i = 0; i < parameters.length; i++) {
				statement.setString(i + 1, parameters[i]);
			}
			statement.registerOutParameter(parameters.length + 1, oracle.jdbc.OracleTypes.CURSOR);
			statement.execute();
			try (ResultSet rs = (ResultSet) statement.getObject(parameters.length + 1)) {
				rs.setFetchSize(FETCH_SIZE);
				List<T> rows = new ArrayList<>();
				while (rs.next()) {
					rows.add(mapper.map(rs, rows.size()));
				}
				return rows;
			}
		} catch (SQLException e) {
			throw new SqlFailure(sql, e, PlsqlFailure.Phase.DICTIONARY);
		} catch (io.github.rponte.penitent.internal.driver.DriverFailure e) {
			throw e.ofCall("reading the dictionary", sql, PlsqlFailure.Phase.DICTIONARY);
		}
	}

	private List<String> strings(String sql, Object... parameters) {
		return query(sql, (rs, n) -> rs.getString(1), parameters);
	}

	/** For queries that always return one row, such as a {@code count(*)}. */
	private int count(String sql, Object... parameters) {
		return query(sql, (rs, n) -> rs.getInt(1), parameters).get(0);
	}

	/** The SQL of the dictionary's queries that varies by version, the dialect's (#562). */
	private DictionaryQueries queries() {
		return dialect().dictionary();
	}

	/** The database's dialect, of the connection's session (#562). */
	public io.github.rponte.penitent.internal.dialect.OracleDialect dialect() {
		return io.github.rponte.penitent.internal.dialect.Session.of(connection).dialect();
	}

	/** The database's major version, such as 12 or 23, which the driver knows without a round trip. */
	public int database() {
		return io.github.rponte.penitent.internal.dialect.Session.of(connection).driver().database();
	}

	public String currentSchema() {
		return strings("select sys_context('userenv', 'current_schema') from dual").get(0);
	}

	/**
	 * What {@code DBMS_UTILITY.NAME_RESOLVE} said of one name, as PL/SQL would resolve it ({@code context => 1}): the
	 * owner, {@code part1} for a package, {@code part2} for a standalone routine, the type of {@code part1} (7, a
	 * procedure; 8, a function; 9, a package), and the object's number, {@code OBJECT_ID} in the dictionary's views;
	 * or the error of a name that does not resolve, {@code ORA-06564} for one, {@code 0} when it resolved. Any other
	 * error of Oracle's is raised, as a failure reading the dictionary.
	 */
	public record Resolution(int error, String message, String schema, String part1, String part2, String dblink,
			int type, long objectNumber) {

		/** Whether the name resolved. */
		public boolean resolved() {
			return error == 0;
		}
	}

	/**
	 * Oracle's errors for a name that does not resolve: {@code ORA-06564}, not there or not accessible;
	 * {@code ORA-00980}, a cycle of synonyms; {@code ORA-04047}, not something PL/SQL calls, as a table or a type;
	 * {@code ORA-01031}, Oracle 12.2's for what this user sees, through {@code DEBUG}, but may not execute, a routine,
	 * a package or a type, where 18c and later give {@code ORA-06564} (#341). Measured on 12.2 and 26ai: never for one
	 * the user may execute, directly, through a role, {@code PUBLIC} or {@code EXECUTE ANY PROCEDURE}; an
	 * {@code ORA-01031} a routine raises comes at its call, not here, as {@code NAME_RESOLVE} runs nothing.
	 */
	private static final java.util.Set<Integer> NOT_RESOLVED = java.util.Set.of(6564, 980, 4047, 1031);

	/**
	 * Each of {@code names}, resolved by Oracle itself, in one round trip (#174): {@code DBMS_UTILITY.NAME_RESOLVE},
	 * which follows synonyms, of synonyms too, in Oracle's own order, in the session's {@code current_schema} and
	 * edition, with the caller's privileges. Each name in a block of its own, so that one that does not resolve does
	 * not stop the others; the answers come back as {@code OUT} binds, never as text to parse. The names go as
	 * PL/SQL would take them: quoted, to be taken as they are. The session's {@code current_schema} comes back with
	 * them, in the same round trip, as the schema an unqualified name resolved in.
	 */
	public Resolutions resolve(List<String> names) {
		return resolve(names, PLSQL);
	}

	/** What {@link #resolve} said of each name, in order, and the {@code current_schema} they resolved in. */
	public record Resolutions(List<Resolution> each, String currentSchema) {
	}

	/** {@code NAME_RESOLVE}'s contexts: a table or a view, PL/SQL, a type. */
	private static final int TABLE = 0;
	private static final int PLSQL = 1;
	private static final int TYPE = 7;

	/** Each of {@code names}, resolved in {@code context}, in one round trip. */
	private Resolutions resolve(List<String> names, int context) {
		StringBuilder block = new StringBuilder("begin\n");
		for (int i = 0; i < names.size(); i++) {
			block.append("""
					  begin
					    dbms_utility.name_resolve(?, :context, ?, ?, ?, ?, ?, ?);
					  exception when others then
					    ? := -sqlcode; ? := sqlerrm;
					  end;
					""");
		}
		String sql = block.append("  ? := sys_context('userenv', 'current_schema');\nend;").toString()
				.replace(":context", String.valueOf(context));
		try (CallableStatement statement = connection.prepareCall(sql)) {
			for (int i = 0; i < names.size(); i++) {
				int first = 1 + i * BINDS_PER_NAME;
				statement.setString(first, names.get(i));
				for (int out = first + 1; out <= first + 4; out++) {
					statement.registerOutParameter(out, Types.VARCHAR);
				}
				statement.registerOutParameter(first + 5, Types.NUMERIC);
				statement.registerOutParameter(first + 6, Types.NUMERIC);
				statement.registerOutParameter(first + 7, Types.NUMERIC);
				statement.registerOutParameter(first + 8, Types.VARCHAR);
			}
			int currentSchema = 1 + names.size() * BINDS_PER_NAME;
			statement.registerOutParameter(currentSchema, Types.VARCHAR);
			statement.execute();
			List<Resolution> resolutions = new ArrayList<>();
			for (int i = 0; i < names.size(); i++) {
				int first = 1 + i * BINDS_PER_NAME;
				// the error is assigned only when NAME_RESOLVE raised one: null, read as 0, when it resolved
				int error = statement.getInt(first + 7);
				if (error != 0 && !NOT_RESOLVED.contains(error)) {
					throw new SqlFailure(sql, new SQLException(statement.getString(first + 8), null, error),
							PlsqlFailure.Phase.DICTIONARY);
				}
				resolutions.add(error != 0
						? new Resolution(error, statement.getString(first + 8), null, null, null, null, 0, 0)
						: new Resolution(0, null, statement.getString(first + 1), statement.getString(first + 2),
								statement.getString(first + 3), statement.getString(first + 4),
								statement.getInt(first + 5), statement.getLong(first + 6)));
			}
			return new Resolutions(resolutions, statement.getString(currentSchema));
		} catch (SQLException e) {
			throw new SqlFailure(sql, e, PlsqlFailure.Phase.DICTIONARY);
		} catch (io.github.rponte.penitent.internal.driver.DriverFailure e) {
			throw e.ofCall("reading the dictionary", sql, PlsqlFailure.Phase.DICTIONARY);
		}
	}

	/** In each name's block: the name; schema, part1, part2, dblink, its type, its object number; the error and its text. */
	private static final int BINDS_PER_NAME = 9;

	/** An object of the database: its owner and name. */
	public record ObjectName(String owner, String name) {
	}

	/**
	 * Where the object of one of {@code types}, {@code TYPE}, {@code PACKAGE}, or {@code TABLE} and {@code VIEW}, named
	 * {@code name} actually is, or empty: resolved by Oracle itself, with {@code NAME_RESOLVE} (#174), as PL/SQL would
	 * resolve the name a block declares. Unless {@code schemaNamed}, the name is resolved in the session's
	 * {@code current_schema}, which {@code owner} is: the object itself, then a private synonym, then a public one,
	 * through synonyms of synonyms; with the schema named, no public synonym counts. The object must be of a kind
	 * asked for: a name that is a function, for a package, does not resolve.
	 *
	 * <p>It replaced a loop of {@code ALL_OBJECTS} and {@code ALL_SYNONYMS}, a query or two per synonym, and
	 * {@code ALL_SYNONYMS} costs about 50 ms a query on 21c: a type through a synonym took about 50 ms there, through a
	 * synonym of a synonym about 100 ms, against under a millisecond.
	 */
	public java.util.Optional<ObjectName> objectBehind(String owner, String name, boolean schemaNamed,
			String... types) {
		List<String> kinds = List.of(types);
		int context = kinds.contains("TYPE") ? TYPE : kinds.contains("PACKAGE") ? PLSQL : TABLE;
		String quoted = schemaNamed ? '"' + owner + "\".\"" + name + '"' : '"' + name + '"';
		Resolution resolution = resolve(List.of(quoted), context).each().get(0);
		if (resolution.resolved() && resolution.dblink() != null) {
			// as if it were not there, before (#75)
			throw new PlsqlMappingException(throughALink("type " + name, resolution) + ": declare the type in this"
					+ " database; Oracle does not carry an OBJECT type through a database link either, PLS-00453");
		}
		if (!resolution.resolved() || !kinds.contains(kindOf(resolution.type()))) {
			return java.util.Optional.empty();
		}
		return java.util.Optional.of(new ObjectName(resolution.schema(),
				resolution.part2() != null ? resolution.part2() : resolution.part1()));
	}

	/**
	 * {@code what}, a name that {@code resolution} says is an object of another database: Oracle resolves the synonym
	 * here, and the object in the database of its link (#75).
	 */
	public static String throughALink(String what, Resolution resolution) {
		String target = java.util.stream.Stream.of(resolution.schema(), resolution.part1(), resolution.part2())
				.filter(java.util.Objects::nonNull).collect(Collectors.joining("."));
		return throughALink(what, new Remote(target, resolution.dblink()));
	}

	/** {@code what}, a name that is a synonym of {@code remote}, an object of another database (#75). */
	public static String throughALink(String what, Remote remote) {
		return what + " is a synonym of " + remote.target() + " in the database of link " + remote.link()
				+ ", which Penitent does not follow";
	}

	/**
	 * {@code what}, a name that is a synonym of this database leading to nothing that can be used as {@code kind}, as
	 * {@code "a package"}: where it points, or the cycle it leads to (#75).
	 */
	public static String broken(String what, Synonym synonym, String kind) {
		if (synonym instanceof Cycle cycle) {
			return what + " leads to a cycle of synonyms, " + String.join(" -> ", cycle.path())
					+ ", which Oracle refuses as resolving to itself, ORA-01775: point one of them to the object";
		}
		return what + " is a synonym of " + ((Dangling) synonym).target() + ", which is not " + kind + " this user may"
				+ " use: it does not exist, it is another kind of object, or it was not granted to this user";
	}

	/** Where a synonym leads, when the name it is did not resolve (#75). */
	public sealed interface Synonym permits Remote, Dangling, Cycle {
	}

	/** An object of another database: its name, as the synonym gives it, and the link to that database. */
	public record Remote(String target, String link) implements Synonym {
	}

	/** A name of this database, {@code OWNER.NAME}, that is not a synonym, at the end of the chain. */
	public record Dangling(String target) implements Synonym {
	}

	/** The synonyms followed, {@code OWNER.NAME}, up to the first one met again. */
	public record Cycle(List<String> path) implements Synonym {
	}

	/**
	 * Where {@code name} leads, as a synonym of {@code owner}'s, or else {@code PUBLIC}'s when {@code publicToo},
	 * through synonyms of synonyms: to an object of another database, to a name of this one that is not a synonym, or
	 * into a cycle; or empty when it is not a synonym. Only for a name that did not resolve: {@code NAME_RESOLVE}
	 * resolves a synonym through a link only when it reaches the object in the other database, and otherwise says
	 * {@code ORA-06564}, as for a synonym of a name that is not there, or not granted, and for a name that is not there,
	 * measured with a link that does not exist, one whose database does not answer, and an object the other database
	 * does not have.
	 *
	 * <p>One query a synonym followed, the private and the public one at once, and one more to find that the last name
	 * is not a synonym. Not on the way of a name that resolves: {@code ALL_SYNONYMS} costs about 60,000 buffer gets and
	 * 65 ms a query on 21c, whatever its shape, where the view builds its tree of synonyms of synonyms before it
	 * filters; under a millisecond on 19c and 26ai. A query of the whole chain, {@code CONNECT BY} or recursive
	 * {@code WITH}, reads every synonym of the database there, measured. Before 19c, each query is read in binary, the
	 * session's NLS put back: see {@link #synonymRowsInBinary} (#415).
	 *
	 * <p>Empty, with no query, when synonyms are not followed ({@code FOLLOW_SYNONYMS_ON_ERROR} off, #394).
	 */
	public java.util.Optional<Synonym> synonymBehind(String owner, String name, boolean publicToo) {
		if (!followSynonyms) {
			return java.util.Optional.empty();
		}
		String at = owner;
		String synonym = name;
		boolean firstStep = true;
		List<String> path = new java.util.ArrayList<>();
		while (synonym != null) {
			String step = at + "." + synonym;
			if (path.contains(step)) {
				path.add(step);
				return java.util.Optional.of(new Cycle(List.copyOf(path)));
			}
			String schema = at;
			List<String[]> rows = synonymRows(schema, synonym, firstStep && publicToo ? "PUBLIC" : schema);
			// the private synonym first, as Oracle resolves the name
			java.util.Optional<String[]> row = rows.stream().filter(r -> schema.equals(r[0])).findFirst()
					.or(() -> rows.stream().findFirst());
			if (row.isEmpty()) {
				return firstStep ? java.util.Optional.empty() : java.util.Optional.of(new Dangling(step));
			}
			String[] found = row.get();
			path.add(found[0] + "." + synonym);
			if (found[3] != null) {
				String target = found[1] != null ? found[1] + "." + found[2] : found[2];
				return java.util.Optional.of(new Remote(target, found[3]));
			}
			at = found[1];
			synonym = found[2];
			firstStep = false;
		}
		return java.util.Optional.empty();
	}

	private List<String[]> synonymRows(String owner, String synonym, String orOwner) {
		if (queries().readsInBinary()) {
			return synonymRowsInBinary(owner, synonym, orOwner);
		}
		return query("select owner, table_owner, table_name, db_link from all_synonyms where synonym_name = ? and owner"
				+ " in (?, ?)", (rs, n) -> new String[] { rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getString(4) }, synonym, owner, orOwner);
	}

	/**
	 * {@link #synonymRows} before 19c, read with {@code NLS_COMP} and {@code NLS_SORT} in binary, in one round trip
	 * that puts the session's own values back, after the read and when it fails (#415). Before 19c, in a session that
	 * compares linguistically, {@code ALL_SYNONYMS} read about 660,000 blocks a query on 12.2, and about 3,000,000 on
	 * 18c, against about 42,000 and 56,000 in binary, whatever the query's shape (#393). {@code ALTER SESSION} commits
	 * nothing: "Session control statements ... do not implicitly commit the current transaction" (Oracle Database SQL
	 * Language Reference). Two rows at most: the owner's synonym and {@code PUBLIC}'s.
	 */
	private List<String[]> synonymRowsInBinary(String owner, String synonym, String orOwner) {
		String sql = """
				declare
				  synonym_in varchar2(128) := ?;
				  owner_in varchar2(128) := ?;
				  or_owner_in varchar2(128) := ?;
				  comp varchar2(64);
				  sort varchar2(64);
				  n pls_integer := 0;
				  type texts is table of varchar2(128) index by pls_integer;
				  owners texts;
				  table_owners texts;
				  table_names texts;
				  links texts;
				  procedure restore is
				  begin
				    execute immediate 'alter session set nls_comp = ' || dbms_assert.simple_sql_name(comp)
				      || ' nls_sort = ' || dbms_assert.simple_sql_name(sort);
				  end;
				begin
				  select max(decode(parameter, 'NLS_COMP', value)), max(decode(parameter, 'NLS_SORT', value))
				    into comp, sort from nls_session_parameters where parameter in ('NLS_COMP', 'NLS_SORT');
				  execute immediate 'alter session set nls_comp = binary nls_sort = binary';
				  begin
				    for s in (select owner, table_owner, table_name, db_link from all_synonyms
				               where synonym_name = synonym_in and owner in (owner_in, or_owner_in)) loop
				      n := n + 1;
				      owners(n) := s.owner;
				      table_owners(n) := s.table_owner;
				      table_names(n) := s.table_name;
				      links(n) := s.db_link;
				    end loop;
				  exception when others then
				    restore;
				    raise;
				  end;
				  restore;
				  ? := n;
				  if n >= 1 then ? := owners(1); ? := table_owners(1); ? := table_names(1); ? := links(1); end if;
				  if n >= 2 then ? := owners(2); ? := table_owners(2); ? := table_names(2); ? := links(2); end if;
				end;""";
		try (CallableStatement statement = connection.prepareCall(sql)) {
			statement.setString(1, synonym);
			statement.setString(2, owner);
			statement.setString(3, orOwner);
			statement.registerOutParameter(4, Types.NUMERIC);
			for (int out = 5; out <= 12; out++) {
				statement.registerOutParameter(out, Types.VARCHAR);
			}
			statement.execute();
			List<String[]> rows = new ArrayList<>();
			for (int row = 0; row < statement.getInt(4); row++) {
				int first = 5 + row * 4;
				rows.add(new String[] { statement.getString(first), statement.getString(first + 1),
						statement.getString(first + 2), statement.getString(first + 3) });
			}
			return rows;
		} catch (SQLException e) {
			throw new SqlFailure(sql, e, PlsqlFailure.Phase.DICTIONARY);
		} catch (io.github.rponte.penitent.internal.driver.DriverFailure e) {
			throw e.ofCall("reading the dictionary", sql, PlsqlFailure.Phase.DICTIONARY);
		}
	}

	/** How to call a routine of another database, which {@link #throughALink} refuses. */
	public static final String THROUGH_A_LINK_WAY_OUT = ": call it from a @PlsqlBlock, as in begin :result :="
			+ " pkg.routine@link(:value); end;, with scalars; a LOB, an OBJECT type and a cursor do not cross a database"
			+ " link";

	/** The kind of object {@code NAME_RESOLVE}'s {@code part1_type} names, as the dictionary's object types. */
	private static String kindOf(int type) {
		return switch (type) {
			case 2 -> "TABLE";
			case 4 -> "VIEW";
			case 9 -> "PACKAGE";
			case 13 -> "TYPE";
			default -> "";
		};
	}

	// ── Routines ─────────────────────────────────────────────────────────────────────────────────────────

	/**
	 * The signatures of {@code routineNames}, in {@code packageName} of {@code owner}, or outside a package when it is
	 * {@code null}. A name without rows, as a routine that does not exist, is left out.
	 *
	 * <p>The count of versions joins a grouped query on the owner and the package, as binds: a count correlated to
	 * each row of {@code ALL_ARGUMENTS}, as {@code p.owner = a.owner}, keeps Oracle from pushing the predicates into
	 * the view {@code ALL_PROCEDURES}, and measured about 15 ms per routine, against a fraction of a millisecond.
	 *
	 * <p>Both queries carry the hint {@code NO_EXPAND}, which keeps the optimizer from OR-expansion, as Oracle's SQL
	 * Language Reference documents it, and from nothing else. On Oracle 21c, in a session with
	 * {@code NLS_COMP = LINGUISTIC} and a linguistic {@code NLS_SORT}, which {@code NLS_LANGUAGE} sets of its own, the
	 * cost-based OR-expansion of 12.2 and later failed on the grouped count with
	 * {@code ORA-00600 [kkqcscpopnWithMap]} and closed the connection (#253), while without the
	 * transformation, with this hint alone, it worked in every such session. A hint the database cannot apply is ignored, never
	 * an error, and {@code LinguisticSessionTest} on 21c tells if it stops being enough. {@code NO_QUERY_TRANSFORMATION}
	 * took as long, but turns off every transformation, more than the step that fails.
	 */
	public RoutineSignatures signatures(String owner, String packageName, Collection<String> routineNames) {
		return signatures(owner, packageName, routineNames, Map.of());
	}

	/**
	 * The signatures of {@code routineNames}, as {@link #signatures(String, String, Collection)}, read by the number
	 * of the object each is in, from {@code objectNumbers}: the package's for every routine of one, or each standalone
	 * routine's own, as {@code NAME_RESOLVE} gives them (#378). A chunk of names that are not all in
	 * {@code objectNumbers} is read by the owner and the names alone.
	 *
	 * <p><b>Why the number.</b> In a PDB, {@code ALL_ARGUMENTS} reaches the arguments through a data link, a query of
	 * Oracle's own on {@code INT$DBA_ARGUMENTS}, which only takes the predicates given as binds or literals. Its
	 * {@code PACKAGE_NAME} is a {@code DECODE} of the object's name, and its {@code OBJECT_NAME} too, so by the owner
	 * and the names it reads every object of the owner and joins them to the whole of {@code ARGUMENT$}: about 7,800
	 * buffer gets a package against a dictionary of an ERP's size, whenever Oracle's result cache, which keeps the data
	 * link's answers, does not hold this one. By the object's number, bound, it reads only that object's rows: about 70.
	 * An {@code OBJECT_ID} taken from a join or a subquery is not passed to the data link, and reads the whole of
	 * {@code ARGUMENT$}. The owner, the package and the names stay in the query, so that a number that now belongs to
	 * another object, after the object was dropped and created again, lists nothing rather than another's arguments:
	 * a routine it does not list is read by its name.
	 *
	 * <p><b>Before 18c, one number at a time.</b> Oracle 12.2 pushes one number, {@code object_id in (?)}, into its
	 * container database's view, and reads the object alone: a package's signatures from about 46,500 buffer gets to
	 * about 110, in either session, with a dictionary of an ERP's size (#354), once the count of versions reads
	 * {@code ALL_PROCEDURES} by the number too: see {@link #versionsByObject}. It does not push several, in any
	 * form measured: {@code in (?, ...)} of 30 standalone routines took about 640 ms, a collection, a {@code WITH} of
	 * the binds or a join about 115 ms, as by name. So there, the standalone routines of an interface are read by their
	 * names when they are more than one, about 113 ms, once for a proxy's interface; from 18c on, by their numbers.
	 */
	public RoutineSignatures signatures(String owner, String packageName, Collection<String> routineNames,
			Map<String, Long> objectNumbers) {
		List<String> names = List.copyOf(new LinkedHashSet<>(routineNames));
		Map<String, Map<String, List<Argument>>> versions = new LinkedHashMap<>();
		Map<ObjectName, SynonymOf> throughSynonyms = new LinkedHashMap<>();
		Map<String, Integer> counted = new HashMap<>();
		// before 18c, a %ROWTYPE argument without the name of its table (#351): routine, overload and position
		Set<List<String>> unnamedRowtypes = new LinkedHashSet<>();
		// the object id of each routine's package, or of each standalone routine, to read their fields by
		Map<String, Long> objectIds = new HashMap<>();
		DictionaryQueries queries = queries();
		for (int from = 0; from < names.size(); from += RoutineSignatures.NAMES_PER_QUERY) {
			List<String> chunk = names.subList(from, Math.min(names.size(), from + RoutineSignatures.NAMES_PER_QUERY));
			List<Long> objects = byObjects(chunk, objectNumbers, queries);
			// the owner, the package and the names: in the count of versions, unless it is by the objects' numbers,
			// then in the arguments, after the objects' numbers
			List<Object> once = new ArrayList<>();
			once.add(owner);
			if (packageName != null) {
				once.add(packageName);
			}
			once.addAll(namesBound(chunk, queries));
			List<Object> binds = new ArrayList<>();
			if (versionsByObject(objects, queries)) {
				binds.addAll(objects);
				if (packageName != null) {
					binds.addAll(namesBound(chunk, queries));
				}
			} else {
				binds.addAll(once);
			}
			binds.addAll(objects);
			binds.addAll(once);
			query(signaturesSql(packageName != null, queries.namesIn(chunk.size()),
					objects.isEmpty() ? null : marks(objects.size()), queries), (rs, n) -> {
				String routine = rs.getString("object_name");
				counted.put(routine, rs.getInt("versions"));
				objectIds.put(routine, rs.getLong("object_id"));
				List<Argument> version = versions.computeIfAbsent(routine, k -> new LinkedHashMap<>())
						.computeIfAbsent(String.valueOf(rs.getString("overload")), k -> new ArrayList<>());
				// a version without arguments shows up as a row without a type
				if (rs.getString("data_type") != null) {
					if ("Y".equals(rs.getString("type_through_synonym"))) {
						throughSynonyms.put(new ObjectName(rs.getString("type_owner"), rs.getString("type_name")),
								synonymKindOf(rs.getString("data_type"), rs.getString("type_subname")));
					}
					if ("PL/SQL RECORD".equals(rs.getString("data_type")) && rs.getString("type_name") == null
							&& rs.getString("type_subname") == null) {
						unnamedRowtypes.add(List.of(routine, String.valueOf(rs.getString("overload")),
								String.valueOf(rs.getInt("position"))));
					}
					version.add(new Argument(
							rs.getInt("position"),
							rs.getString("argument_name"),
							argumentDataType(rs.getString("data_type"), rs.getString("type_name")),
							rs.getString("in_out"),
							rs.getString("type_owner"),
							rs.getString("type_name"),
							rs.getString("type_subname"),
							"Y".equals(rs.getString("defaulted")),
							rs.getString("pls_type"),
							integerOrNull(rs, "data_precision"),
							integerOrNull(rs, "data_scale")));
				}
				return null;
			}, binds.toArray());
		}
		Map<ObjectName, ObjectName> behind = throughSynonyms.isEmpty() ? Map.of() : objectsBehind(throughSynonyms);
		// only before 18c, as on 12.2: from 18c on, ALL_ARGUMENTS names a %ROWTYPE's table, and none is unnamed
		Shapes shapes = unnamedRowtypes.isEmpty() ? Shapes.NONE
				: rowtypesOfTheSameShape(owner, packageName, unnamedRowtypes, objectIds);
		boolean cursorsListed = dialect().hasPlsqlTypeViews();
		Map<String, RoutineSignatures.Listing> routines = new HashMap<>();
		versions.forEach((routine, byOverload) -> {
			Map<String, List<Argument>> copied = new LinkedHashMap<>();
			byOverload.forEach((overload, arguments) -> copied.put(overload, arguments.stream()
					.map(argument -> behindSynonym(argument, behind))
					.map(argument -> ofShape(argument, owner, packageName,
							shapes.of(List.of(routine, overload, String.valueOf(argument.position()))), cursorsListed))
					.toList()));
			routines.put(routine, new RoutineSignatures.Listing(java.util.Collections.unmodifiableMap(copied), counted.get(routine)));
		});
		return RoutineSignatures.of(routines);
	}

	/** {@code argument} with the type behind its synonym, if {@code behind} has one for it; else as it is. */
	private static Argument behindSynonym(Argument argument, Map<ObjectName, ObjectName> behind) {
		ObjectName target = argument.typeOwner() == null ? null
				: behind.get(new ObjectName(argument.typeOwner(), argument.typeName()));
		if (target == null) {
			return argument;
		}
		return new Argument(argument.position(), argument.name(), argument.dataType(), argument.inOut(),
				target.owner(), target.name(), argument.typeSubname(), argument.defaulted(), argument.plsType(),
				argument.precision(), argument.scale());
	}

	/**
	 * {@code argument} as the {@code %ROWTYPE} of the table or the cursor of its shape, if there is one for it; else as
	 * it is. It is described as the dictionary describes either from 18c on, with {@code PLS_TYPE} {@code ROWTYPE},
	 * which Oracle 12.2 leaves empty, measured: what reads the signature, as the mocks do, tells it as on 18c (#351); a
	 * cursor's by its package and its name, as {@code TYPE_NAME} and {@code TYPE_SUBNAME} (#350). Without a shape,
	 * where the package's cursors are not listed, as on 11.2, with {@link Argument#UNLISTED_CURSORS}, for its refusal.
	 */
	static Argument ofShape(Argument argument, String owner, String packageName, Shape shape, boolean cursorsListed) {
		if (shape == null) {
			// on a database that lists no package's cursors, as 11.2, an unnamed %ROWTYPE says so, for its refusal (#685)
			return cursorsListed || !"PL/SQL RECORD".equals(argument.dataType()) || argument.typeName() != null
					|| argument.typeSubname() != null ? argument
							: new Argument(argument.position(), argument.name(), argument.dataType(), argument.inOut(),
									null, null, null, argument.defaulted(), Argument.UNLISTED_CURSORS,
									argument.precision(), argument.scale());
		}
		return shape.table() != null
				? new Argument(argument.position(), argument.name(), argument.dataType(), argument.inOut(),
						shape.table().owner(), shape.table().name(), null, argument.defaulted(), "ROWTYPE",
						argument.precision(), argument.scale())
				: new Argument(argument.position(), argument.name(), argument.dataType(), argument.inOut(),
						shape.cursor().container().owner(), shape.cursor().container().name(), shape.cursor().name(),
						argument.defaulted(), "ROWTYPE", argument.precision(), argument.scale());
	}

	/**
	 * What a {@code %ROWTYPE} argument is of: a table or a view, or a cursor, of the routine's package or of another
	 * (#382).
	 */
	private record Shape(ObjectName table, CursorOf cursor) {
	}

	/** A cursor of a package, by its name, without the {@code %ROWTYPE} the dictionary lists its row with. */
	private record CursorOf(ObjectName container, String name) {
	}

	/** The {@link Shape} of each {@code %ROWTYPE} argument that has one, by routine, overload and position. */
	private record Shapes(Map<List<String>, Shape> byArgument) {

		static final Shapes NONE = new Shapes(Map.of());

		Shape of(List<String> argument) {
			return byArgument.get(argument);
		}
	}

	/**
	 * A field of a {@code %ROWTYPE} argument, or a column of a table, a view or a cursor, to compare their shapes: by
	 * its name, where it has one, and by its type, precision, scale and length, as {@link FieldType} compares them
	 * (#429).
	 */
	private record Field(String name, FieldType type) {
	}

	/** The types of {@code fields}, in their order. */
	private static List<FieldType> types(List<Field> fields) {
		return fields.stream().map(Field::type).toList();
	}

	/** How {@code fields}, an argument's, compare with {@code columns}, a table's: name by name, and type by type. */
	private static FieldType.Match shapeMatch(List<Field> fields, List<Field> columns) {
		if (fields.size() != columns.size()) {
			return FieldType.Match.DIFFERENT;
		}
		for (int i = 0; i < fields.size(); i++) {
			if (!fields.get(i).name().equals(columns.get(i).name())) {
				return FieldType.Match.DIFFERENT;
			}
		}
		return FieldType.Match.of(types(fields), types(columns));
	}

	/**
	 * How {@code fields}, an argument's, compare with {@code columns}, a cursor's, type by type, in their order: the
	 * dictionary does not name a cursor's columns before 19c (#350, #347).
	 */
	private static FieldType.Match typesMatch(List<Field> fields, List<Field> columns) {
		return FieldType.Match.of(types(fields), types(columns));
	}

	/**
	 * Which of {@code candidates}, in their order, an argument of {@code fields} binds as, by {@code match} (#429): the
	 * first whose types are its exactly, which binds as it does. Else {@code null}, refused: one that only
	 * {@link FieldType.Match#MAYBE may be} its, as a cursor of {@code FLOAT}s whose precision the dictionary does not
	 * give, is not taken, since bound as the wrong one a value would lose digits without an error.
	 */
	private static <K> K chosen(List<Field> fields, Map<K, List<Field>> candidates,
			java.util.function.BiFunction<List<Field>, List<Field>, FieldType.Match> match) {
		for (Map.Entry<K, List<Field>> candidate : candidates.entrySet()) {
			if (match.apply(fields, candidate.getValue()) == FieldType.Match.SAME) {
				return candidate.getKey();
			}
		}
		return null;
	}

	/**
	 * A table or a view of the same shape as each {@code %ROWTYPE} argument whose table the dictionary does not name,
	 * by routine, overload and position (#351). Before 18c, as on Oracle 12.2, {@code ALL_ARGUMENTS} leaves the
	 * argument's {@code TYPE_OWNER} and {@code TYPE_NAME} empty, and lists its fields as the rows that follow it, one
	 * level down. PL/SQL and the driver bind a RECORD by its shape, measured on 12.2: the {@code %ROWTYPE} of another
	 * table, of the same columns, in the same order and of the same types, makes the same call, its values in and out;
	 * a column more, another order or another type fails with {@code ORA-06550}. So the argument is bound as the
	 * {@code %ROWTYPE} of a table or a view the package or the routine depends on, directly or through a synonym,
	 * whose columns are its fields, name by name: two such tables make the same call. Without one, it is bound as the
	 * {@code %ROWTYPE} of a cursor of the package whose columns have its fields' types, in their order, the names of
	 * which the dictionary does not give before 19c (#350, #347); a table first, whose columns' names are checked, so
	 * that an argument #351 bound as a table's still is, and the cursors read only for an argument no table fits (#393).
	 *
	 * <p>The types compare in full, precision, scale and length included, as {@link FieldType} does (#429): the driver
	 * passes the RECORD by position, in the precision of the type it is bound as, so a table or a cursor of the same
	 * bare types and another precision, read first, rounded a {@code NUMBER(10,2)} to an integer on its way out, cut
	 * a {@code TIMESTAMP(6)}'s fraction on its way in and out, padded a {@code CHAR(5)} to 10, and refused values the
	 * routine takes, measured on 12.2. Where the dictionary does not give a type's precision, as for a cursor's
	 * {@code FLOAT}, the argument is refused rather than bound as one that may round it; see {@link #chosen}.
	 *
	 * <p>Without either, the argument stays without a name, and {@link Argument#compositeType} refuses it (#340).
	 */
	private Shapes rowtypesOfTheSameShape(String owner, String packageName, Set<List<String>> unnamed,
			Map<String, Long> objectIds) {
		Map<List<String>, List<Field>> fields = rowtypeFields(owner, packageName, unnamed, objectIds);
		Set<String> containers = new LinkedHashSet<>();
		if (packageName != null) {
			containers.add(packageName);
		} else {
			unnamed.forEach(key -> containers.add(key.get(0)));
		}
		Depended depended = depended(owner, containers);
		Map<List<String>, Shape> shapes = new HashMap<>();
		Map<List<String>, List<Field>> left = new LinkedHashMap<>();
		fields.forEach((key, argumentFields) -> {
			ObjectName table = chosen(argumentFields, depended.tables(), Dictionary::shapeMatch);
			if (table != null) {
				shapes.put(key, new Shape(table, null));
			} else {
				left.put(key, argumentFields);
			}
		});
		// the cursors only for an argument that no table fits: they cost about 32,000 buffer gets on 12.2, even when
		// the package has none (#393), about 600 a package since #360
		if (!left.isEmpty() && packageName != null) {
			bindToCursors(left, shapes, cursorsOf(List.of(new ObjectName(owner, packageName))));
		}
		// then another package's, for an argument that none of its own fits: of a package the spec depends on, directly
		// or through a synonym, as one that takes another's %ROWTYPE does, measured on 12.2 (#382)
		if (!left.isEmpty()) {
			List<ObjectName> packages = packagesOf(owner, packageName, containers, objectIds, depended);
			if (!packages.isEmpty()) {
				bindToCursors(left, shapes, cursorsOf(packages));
			}
		}
		return new Shapes(shapes);
	}

	/** Binds each of {@code left} that one of {@code cursors} fits as it, and takes it out of {@code left}. */
	private static void bindToCursors(Map<List<String>, List<Field>> left, Map<List<String>, Shape> shapes,
			Map<CursorOf, List<Field>> cursors) {
		left.entrySet().removeIf(argument -> {
			CursorOf cursor = chosen(argument.getValue(), cursors, Dictionary::typesMatch);
			if (cursor == null) {
				return false;
			}
			shapes.put(argument.getKey(), new Shape(null, cursor));
			return true;
		});
	}

	/**
	 * The packages {@code containers} depend on, directly and through a synonym, for their cursors (#382), but SYS's, as
	 * {@code STANDARD}, which every spec depends on: a cursor of one is never the argument's, and a cursor of exactly
	 * its types, if one were, would bind as it does. A synonym of a package resolves as Oracle resolves it, as a
	 * table's does; one that does not resolve to a package, as one of a table, is left out.
	 */
	private List<ObjectName> packagesOf(String owner, String packageName, Set<String> containers,
			Map<String, Long> objectIds, Depended depended) {
		Set<ObjectName> packages = new LinkedHashSet<>();
		// in a query of their own, only for an argument that needs them: in the tables' query, each package joined to
		// ALL_TAB_COLUMNS, and every %ROWTYPE argument paid for it, up to 650 buffer gets and 27 ms more a first call in
		// a session that compares linguistically, measured on 12.2 with an ERP's dictionary. By the object id of the
		// package or the routine, as the signatures are read since #354: PUBLIC_DEPENDENCY lists dependencies by object
		// number, and ALL_OBJECTS leaves out what the user cannot see, about 55 buffer gets and 1 ms there, in both
		// sessions, where ALL_DEPENDENCIES by owner and name read about 470 and 490
		for (String container : containers) {
			Long id = packageName != null
					? objectIds.values().stream().filter(n -> n != null && n != 0L).findFirst().orElse(null)
					: objectIds.get(container);
			if (id != null && id != 0L) {
				query("""
						select o.owner, o.object_name
						  from public_dependency d
						  join all_objects o on o.object_id = d.referenced_object_id
						 where d.object_id = ? and o.object_type = 'PACKAGE'
						""", (rs, n) -> packages.add(new ObjectName(rs.getString(1), rs.getString(2))), id);
			} else {
				// without its object id: by owner and name, with IN lists, as with = Oracle takes another plan, of
				// about 4,100 buffer gets linguistically, measured on 12.2 with an ERP's dictionary
				query("""
						select d.referenced_owner, d.referenced_name
						  from all_dependencies d
						 where d.owner = ? and d.name = ? and d.type in ('PACKAGE', 'PROCEDURE', 'FUNCTION')
						   and d.referenced_type in ('PACKAGE')
						""", (rs, n) -> packages.add(new ObjectName(rs.getString(1), rs.getString(2))), owner,
						container);
			}
		}
		if (!depended.synonyms().isEmpty()) {
			Map<ObjectName, SynonymOf> synonyms = new LinkedHashMap<>();
			depended.synonyms().forEach(synonym -> synonyms.put(synonym, SynonymOf.PACKAGE));
			packages.addAll(objectsBehind(synonyms).values());
		}
		packages.removeIf(container -> "SYS".equals(container.owner()));
		return List.copyOf(packages);
	}

	private static final String ROWTYPE_SUFFIX = "%ROWTYPE";

	/**
	 * The tables and views that {@code containers}, packages or routines of {@code owner}, depend on, directly or
	 * through a synonym, each with its columns, in their order, by owner and name (#351).
	 *
	 * <p>Only before 18c, as on Oracle 12.2, where the dictionary names neither the table of a {@code %ROWTYPE}
	 * argument nor a cursor's columns: for {@link #rowtypesOfTheSameShape}, and for {@link #cursorColumnsNamed} when
	 * two shapes could name a cursor's columns. From 18c on, {@code ALL_ARGUMENTS} names the table; on 18c, a cursor's
	 * columns are not named here, as its {@code ALL_ARGUMENTS} lists no fields (#347).
	 *
	 * <p>The synonyms are resolved by {@code NAME_RESOLVE}, through a synonym of a synonym too, all in one round trip,
	 * as {@link #objectsBehind} resolves types' (#414). Not {@code ALL_SYNONYMS}: on 12.2 it cost about 42,000 buffer
	 * gets a query in a session that compares in binary, and about 660,000 in one that compares linguistically, 41 s
	 * on an emulated database, whatever the query's shape, and whether the package depends on a synonym or not (#393).
	 * These ways cost under 1,000 together.
	 */
	private Map<ObjectName, List<Field>> dependedTables(String owner, Set<String> containers) {
		return depended(owner, containers).tables();
	}

	/**
	 * What {@code containers}, packages or routines of {@code owner}, depend on, as {@link #dependedTables} reads it:
	 * the tables and views, each with its columns, and the synonyms that resolve to no table, which may be a
	 * package's (#382).
	 */
	private record Depended(Map<ObjectName, List<Field>> tables, List<ObjectName> synonyms) {
	}

	private Depended depended(String owner, Set<String> containers) {
		Map<ObjectName, List<Field>> tables = new java.util.TreeMap<>(TABLE_ORDER);
		Map<ObjectName, SynonymOf> synonyms = new LinkedHashMap<>();
		// before 19c, in binary: in a session that compares linguistically, the query took 25 ms on 12.2 with an ERP's
		// dictionary, 13 in binary, the same rows (#430)
		boolean inBinary = queries().readsInBinary();
		String sql = """
					select d.referenced_owner, d.referenced_name, d.referenced_type,
					       c.column_name, c.data_type, c.data_type_owner, c.data_length, c.data_precision, c.data_scale,
					       c.char_length, c.char_used
					  from all_dependencies d
					  left join all_tab_columns c
					    on c.owner = d.referenced_owner and c.table_name = d.referenced_name and c.column_id is not null
					 where d.owner = ? and d.name = ? and d.type in ('PACKAGE', 'PROCEDURE', 'FUNCTION')
					   and d.referenced_type in ('TABLE', 'VIEW', 'SYNONYM')
					 order by d.referenced_owner, d.referenced_name, c.column_id
					""";
		RowMapper<Object> row = (rs, n) -> {
			ObjectName name = new ObjectName(rs.getString(1), rs.getString(2));
			if ("SYNONYM".equals(rs.getString(3))) {
				synonyms.put(name, SynonymOf.TABLE);
			} else if (rs.getString(4) != null) {
				tables.computeIfAbsent(name, k -> new ArrayList<>()).add(new Field(rs.getString(4), columnType(rs)));
			}
			return null;
		};
		for (String container : containers) {
			if (inBinary) {
				queryInBinary(sql, row, owner, container);
			} else {
				query(sql, row, owner, container);
			}
		}
		List<ObjectName> notTables = new ArrayList<>();
		if (!synonyms.isEmpty()) {
			Map<ObjectName, ObjectName> resolved = objectsBehind(synonyms);
			List<ObjectName> behind = resolved.values().stream().distinct()
					.filter(table -> !tables.containsKey(table)).toList();
			tables.putAll(columnsOf(behind));
			synonyms.keySet().stream().filter(synonym -> !resolved.containsKey(synonym)).forEach(notTables::add);
		}
		return new Depended(tables, notTables);
	}

	/** The tables in the order {@link #rowtypesOfTheSameShape} takes the first of: by owner, then by name (#351). */
	private static final java.util.Comparator<ObjectName> TABLE_ORDER = java.util.Comparator
			.comparing(ObjectName::owner).thenComparing(ObjectName::name);

	/** The columns of each of {@code tables}, in their order; a table the user cannot see is left out. */
	private Map<ObjectName, List<Field>> columnsOf(List<ObjectName> tables) {
		Map<ObjectName, List<Field>> columns = new LinkedHashMap<>();
		for (int from = 0; from < tables.size(); from += NAMES_PER_RESOLVE) {
			List<ObjectName> chunk = tables.subList(from, Math.min(tables.size(), from + NAMES_PER_RESOLVE));
			List<Object> binds = new ArrayList<>();
			chunk.forEach(table -> {
				binds.add(table.owner());
				binds.add(table.name());
			});
			query("""
					select owner, table_name, column_name, data_type, data_type_owner, data_length, data_precision,
					       data_scale, char_length, char_used
					  from all_tab_columns
					 where (owner, table_name) in (:pairs) and column_id is not null
					 order by owner, table_name, column_id
					""".replace(":pairs", String.join(", ", java.util.Collections.nCopies(chunk.size(), "(?, ?)"))),
					(rs, n) -> columns.computeIfAbsent(new ObjectName(rs.getString(1), rs.getString(2)),
							k -> new ArrayList<>()).add(new Field(rs.getString(3), columnType(rs))),
					binds.toArray());
		}
		return columns;
	}

	/**
	 * The cursors of {@code packageName}, by the name the dictionary gives their row, {@code CURSOR%ROWTYPE}, each with
	 * its columns' types, in their order (#350). {@code ALL_PLSQL_TYPES} lists a cursor's row, of typecode
	 * {@code CURSOR ROWTYPE}, on every version, and not a table's; before 19c, as on Oracle 12.2 and 18c (#347),
	 * {@code ALL_PLSQL_TYPE_ATTRS} names its columns {@code ATTR_1}, {@code ATTR_2}..., so they go without a name.
	 * Before 18c, the views are read through the indexes of the package's types, not the whole of {@code TYPE$}
	 * (#360), by hints that depend on the text of 12.2's views and of this query: see {@code TYPES_BY_PACKAGE}.
	 */
	private Map<CursorOf, List<Field>> cursorsOf(List<ObjectName> packages) {
		Map<CursorOf, List<Field>> cursors = new LinkedHashMap<>();
		if (!dialect().hasPlsqlTypeViews()) {
			// Oracle 11.2 has no list of a package's cursors, ALL_PLSQL_TYPES: a %ROWTYPE argument no table fits stays
			// without a name, and is refused as such (#340, #451)
			return cursors;
		}
		for (int from = 0; from < packages.size(); from += NAMES_PER_RESOLVE) {
			List<ObjectName> chunk = packages.subList(from, Math.min(packages.size(), from + NAMES_PER_RESOLVE));
			List<Object> binds = new ArrayList<>();
			chunk.forEach(container -> {
				binds.add(container.owner());
				binds.add(container.name());
			});
			// before 18c, through the indexes of the package's types, not the whole of TYPE$ (#360): the hints name
			// blocks of both views as 12.2 numbers them in this query, so a change to its text has them found again,
			// see CURSOR_TYPES_BY_PACKAGE; they apply to a list of packages too, about 600 buffer gets a package,
			// measured on 12.2 with an ERP's dictionary, and 30 times that without them (#382)
			query("""
					select :hint a.owner, a.package_name, a.type_name, a.attr_type_name, a.attr_type_owner, a.length,
					       a.precision, a.scale, a.char_used
					  from all_plsql_types t
					  join all_plsql_type_attrs a
					    on a.owner = t.owner and a.package_name = t.package_name and a.type_name = t.type_name
					 where (t.owner, t.package_name) in (:pairs) and t.typecode = 'CURSOR ROWTYPE'
					 order by a.owner, a.package_name, a.type_name, a.attr_no
					""".replace(":hint", queries().hinted(CURSOR_TYPES_BY_PACKAGE))
					.replace(":pairs", String.join(", ", java.util.Collections.nCopies(chunk.size(), "(?, ?)"))),
					(rs, n) -> {
						String rowtype = rs.getString("type_name");
						cursors.computeIfAbsent(new CursorOf(new ObjectName(rs.getString("owner"),
								rs.getString("package_name")), rowtype.substring(0, rowtype.length()
										- ROWTYPE_SUFFIX.length())), k -> new ArrayList<>())
								.add(new Field(null, FieldType.ofAttribute(rs.getString("attr_type_name"),
										rs.getString("attr_type_owner"), integerOrNull(rs, "length"),
										integerOrNull(rs, "precision"), integerOrNull(rs, "scale"),
										rs.getString("char_used"))));
						return null;
					}, binds.toArray());
		}
		return cursors;
	}

	/** A column's type, from a row of {@code ALL_TAB_COLUMNS} (#429). */
	private static FieldType columnType(java.sql.ResultSet rs) throws SQLException {
		return FieldType.ofColumn(rs.getString("data_type"), rs.getString("data_type_owner"),
				integerOrNull(rs, "data_length"), integerOrNull(rs, "data_precision"), integerOrNull(rs, "data_scale"),
				integerOrNull(rs, "char_length"), rs.getString("char_used"));
	}

	/** An argument's field's type, from a row of {@code ALL_ARGUMENTS} one level down (#429). */
	private static FieldType argumentType(java.sql.ResultSet rs) throws SQLException {
		return FieldType.ofArgument(rs.getString("data_type"), integerOrNull(rs, "data_length"),
				integerOrNull(rs, "data_precision"), integerOrNull(rs, "data_scale"), integerOrNull(rs, "char_length"),
				rs.getString("char_used"), rs.getString("type_owner"), rs.getString("type_name"));
	}

	/**
	 * The fields of each of {@code unnamed}: the rows one level down that follow the argument in its routine. Read by
	 * the object id of the package, or of the one standalone routine, as the signatures are (#354): by owner and name,
	 * {@code ALL_ARGUMENTS} reads every object of the owner's schema. Several standalone routines go by name, as Oracle
	 * 12.2 does not push a list of object ids into the view.
	 */
	private Map<List<String>, List<Field>> rowtypeFields(String owner, String packageName, Set<List<String>> unnamed,
			Map<String, Long> objectIds) {
		List<String> routines = unnamed.stream().map(key -> key.get(0)).distinct().toList();
		DictionaryQueries queries = queries();
		Set<Long> ids = new LinkedHashSet<>();
		routines.forEach(routine -> ids.add(objectIds.getOrDefault(routine, 0L)));
		boolean byId = ids.size() == 1 && !ids.contains(0L);
		List<Object> binds = new ArrayList<>();
		if (byId) {
			binds.add(ids.iterator().next());
		} else {
			binds.add(owner);
			if (packageName != null) {
				binds.add(packageName);
			}
		}
		binds.addAll(namesBound(routines, queries));
		Map<List<String>, List<Field>> fields = new LinkedHashMap<>();
		var current = new Object() {
			List<String> key;
		};
		query("""
				select :hint a.object_name, a.overload, a.position, a.data_level, a.argument_name, a.data_type,
				       a.type_owner, a.type_name, a.data_length, a.data_precision, a.data_scale, a.char_length,
				       a.char_used
				  from all_arguments a
				 where :object and a.object_name in (:names) and a.data_level <= 1
				 order by a.object_name, a.overload nulls first, a.sequence
				""".replace(":hint", queries.serialHint())
				.replace(":object", byId ? "a.object_id = ?"
						: packageName != null ? "a.owner = ? and a.package_name = ?"
								: "a.owner = ? and a.package_name is null")
				.replace(":names", queries.namesIn(routines.size())), (rs, n) -> {
					if (rs.getInt("data_level") == 0) {
						List<String> key = List.of(rs.getString("object_name"), String.valueOf(rs.getString("overload")),
								String.valueOf(rs.getInt("position")));
						current.key = unnamed.contains(key) ? key : null;
						if (current.key != null) {
							fields.put(key, new ArrayList<>());
						}
					} else if (current.key != null) {
						fields.get(current.key).add(new Field(rs.getString("argument_name"), argumentType(rs)));
					}
					return null;
				}, binds.toArray());
		return fields;
	}

	/** What a synonym the dictionary records for a type points to, as {@code NAME_RESOLVE} resolves it in. */
	public enum SynonymOf {
		/** The package of a RECORD or a collection it declares. */
		PACKAGE(PLSQL, 9),
		/** An OBJECT or a collection of the schema. */
		TYPE(Dictionary.TYPE, 13),
		/** The table or view of a {@code %ROWTYPE}. */
		TABLE(Dictionary.TABLE, 2, 4);

		private final int context;
		private final Set<Integer> objectTypes;

		SynonymOf(int context, Integer... objectTypes) {
			this.context = context;
			this.objectTypes = Set.of(objectTypes);
		}
	}

	/** What a type of {@code dataType} names: a package's type has a subname; a RECORD without one is a %ROWTYPE. */
	private static SynonymOf synonymKindOf(String dataType, String typeSubname) {
		if (typeSubname != null) {
			return SynonymOf.PACKAGE;
		}
		return "PL/SQL RECORD".equals(dataType) ? SynonymOf.TABLE : SynonymOf.TYPE;
	}

	/**
	 * The object behind each of {@code synonyms}, resolved by Oracle itself with {@code NAME_RESOLVE}, as the code
	 * that names it was (#287): the dictionary records a type that a routine, an attribute or an element names through
	 * a synonym, {@code PUBLIC}'s or a schema's, by the synonym, not by the type. Each name goes with its owner, so a
	 * public synonym is {@code "PUBLIC"."NAME"}, which resolves whatever the session's schema; a synonym of a synonym
	 * resolves in the same call. All the names of a kind go in one round trip.
	 *
	 * <p>Left out: a name that is not a synonym, one whose target is in another database, or is not of the kind
	 * expected, and one Oracle does not resolve, such as a cycle or a target that is gone, which no compiled code can
	 * name. Not {@code ALL_SYNONYMS}, whose view on 21c builds the tree of every synonym of the database before it
	 * filters, about 45 ms a query whatever the names, and takes a query per step of a chain: {@code NAME_RESOLVE} took
	 * under a millisecond there, and gave the same targets, as on 26ai.
	 */
	public Map<ObjectName, ObjectName> objectsBehind(Map<ObjectName, SynonymOf> synonyms) {
		Map<ObjectName, ObjectName> behind = new HashMap<>();
		Map<SynonymOf, List<ObjectName>> byKind = new java.util.EnumMap<>(SynonymOf.class);
		synonyms.forEach((name, kind) -> byKind.computeIfAbsent(kind, k -> new ArrayList<>()).add(name));
		byKind.forEach((kind, names) -> {
			for (int from = 0; from < names.size(); from += NAMES_PER_RESOLVE) {
				List<ObjectName> chunk = names.subList(from, Math.min(names.size(), from + NAMES_PER_RESOLVE));
				List<Resolution> each = resolve(chunk.stream()
						.map(name -> '"' + name.owner() + "\".\"" + name.name() + '"').toList(), kind.context).each();
				for (int i = 0; i < chunk.size(); i++) {
					Resolution resolution = each.get(i);
					if (!resolution.resolved() || resolution.dblink() != null
							|| !kind.objectTypes.contains(resolution.type()) || resolution.part2() != null) {
						continue;
					}
					ObjectName target = new ObjectName(resolution.schema(), resolution.part1());
					if (!target.equals(chunk.get(i))) {
						behind.put(chunk.get(i), target);
					}
				}
			}
		});
		return behind;
	}

	/**
	 * The numbers of the objects {@code chunk} is in, to read it by, from {@code objectNumbers}; none, to read it by the
	 * names, when one of its names has no number, or when it is in more objects than one before 18c, which does not push
	 * a list of numbers into its views: see {@link #signatures(String, String, Collection, Map)}.
	 */
	static List<Long> byObjects(List<String> chunk, Map<String, Long> objectNumbers, DictionaryQueries queries) {
		if (!objectNumbers.keySet().containsAll(chunk)) {
			return List.of();
		}
		List<Long> objects = chunk.stream().map(objectNumbers::get).distinct().toList();
		return !queries.readsSeveralObjectsByNumber() && objects.size() > 1 ? List.of() : objects;
	}

	/** How many names one call of {@code NAME_RESOLVE}'s block takes, as for the routines' names: 9 binds each. */
	private static final int NAMES_PER_RESOLVE = 50;


	/*
	 * The hints that read a package's types through the indexes that hold their package's object number, before 18c
	 * (#360). The views of a package's types reach them by TYPE$.PACKAGE_OBJ# and COLLECTION$.PACKAGE_OBJ#, which no
	 * index leads with, so on 12.2 Oracle reads the whole of the TYPE$ cluster, or of COLLECTION$, in some branches of
	 * the view's UNION: 3,000 to 7,000 buffer gets a query with the test image's dictionary, 11,600 to 20,200 with an
	 * ERP's, growing with every type of the database. I_TYPE6 (TOID, VERSION#, TYP_NAME, PACKAGE_OBJ#) and
	 * I_COLLECTION1 (TOID, VERSION#, PACKAGE_OBJ#) hold the number, and a fast full scan of them read 40 to 400, with
	 * the same rows. The views have no column of the package's object id, so the filter cannot change, as it did for
	 * ALL_ARGUMENTS (#354).
	 *
	 * Only before 18c: from 18c on the queries go without them, and 26ai reads the same views in a few hundred buffer
	 * gets at most.
	 *
	 * FRAGILE: each hint names a branch inside a SYS view by its query block, as 12.2's plan numbers them (SEL$1 is
	 * the query, the view's branches follow, and in a join the second view's are numbered after the first's), and an
	 * alias of that branch, "T" for TYPE$ or "C" for COLLECTION$. They depend on the text of 12.2's views, which Oracle
	 * does not document and a patch may change, and on the text of the query that carries them. A hint whose block,
	 * alias or index does not exist is ignored without an error: the query still returns the right rows, only it reads
	 * the whole of TYPE$ again. So:
	 * - a change to one of these queries, as another view, a join, a subquery or a reordering, renumbers the blocks:
	 *   find them again in the plan's ALIAS section (DBMS_XPLAN.DISPLAY_CURSOR(sql_id, child, 'ALLSTATS LAST ALIAS'))
	 *   and update the hints;
	 * - DictionaryQueriesTest.package_types_in_few_buffer_gets fails on 12.2 when the hints stop applying, as it fails
	 *   without them.
	 */
	private static final String TYPES_BY_PACKAGE = "INDEX_FFS(@\"SEL$2\" \"T\"@\"SEL$2\" I_TYPE6)";

	/*
	 * The view's third branch, of a table's %ROWTYPE as an attribute, goes from the attributes to OID$ and to the
	 * table's object, AO, a view of OBJ$ whose block is SEL$69. In a session that compares linguistically, the filters
	 * by owner and package reach no index, and 12.2 started from OID$ and the whole of OBJ$, then looked up
	 * ATTRIBUTE$ for each, 764 times: 2,100 buffer gets. Started from the package's types and their attributes, and
	 * reaching the table's object by its number, as in binary.
	 */
	private static final String TYPE_ATTRS_BY_PACKAGE = "INDEX_FFS(@\"SEL$2\" \"T\"@\"SEL$2\" I_TYPE6)"
			+ " INDEX_FFS(@\"SEL$54\" \"T\"@\"SEL$54\" I_TYPE6) LEADING(@\"SEL$54\" \"T\"@\"SEL$54\" \"A\"@\"SEL$54\")"
			+ " USE_NL(@\"SEL$54\" \"A\"@\"SEL$54\") USE_NL(@\"SEL$69\" \"O\"@\"SEL$69\")";

	/**
	 * ALL_PLSQL_TYPES joined to ALL_PLSQL_TYPE_ATTRS: the attributes' blocks come after the 14 of the types'. Without the
	 * third branch's join order: a cursor's columns are not a table's %ROWTYPE, and led as the RECORDs' are, the query
	 * read 2,500 buffer gets, where it reads about 300.
	 */
	private static final String CURSOR_TYPES_BY_PACKAGE = TYPES_BY_PACKAGE
			+ " INDEX_FFS(@\"SEL$16\" \"T\"@\"SEL$16\" I_TYPE6) INDEX_FFS(@\"SEL$68\" \"T\"@\"SEL$68\" I_TYPE6)";

	private static final String COLL_TYPES_BY_PACKAGE = "INDEX_FFS(@\"SEL$2\" \"C\"@\"SEL$2\" I_COLLECTION1)"
			+ " INDEX_FFS(@\"SEL$32\" \"C\"@\"SEL$32\" I_COLLECTION1) INDEX_FFS(@\"SEL$62\" \"C\"@\"SEL$62\" I_COLLECTION1)";



	/** The binds of {@code names}, for {@link DictionaryQueries#namesIn}: a collection, or one bind for each. */
	private List<Object> namesBound(List<String> names, DictionaryQueries queries) {
		if (!queries.bindsNamesAsCollection()) {
			return List.copyOf(names);
		}
		try {
			return List.of(OracleArrays.create(connection, "SYS.ODCIVARCHAR2LIST", names.toArray(new String[0])));
		} catch (SQLException e) {
			throw new SqlFailure("SYS.ODCIVARCHAR2LIST", e, PlsqlFailure.Phase.DICTIONARY);
		}
	}

	/**
	 * Whether an argument's type is named through a synonym, public or private, which gives the argument the synonym's
	 * owner and name, not the type's (#287): by {@code ALL_ARGUMENTS.TYPE_OBJECT_TYPE}, which names nothing then; where
	 * the version has no such column (#339), among the synonyms in {@code ALL_OBJECTS}, since a schema cannot have a
	 * synonym and a type of the same name, which costs more.
	 */
	private static String throughSynonym(DictionaryQueries queries) {
		if (queries.hasArgumentTypeObjectType()) {
			return "case when a.type_owner is not null and a.type_object_type is null then 'Y' end";
		}
		return "case when a.type_owner is not null and exists (select 1 from all_objects o where o.owner = a.type_owner"
				+ " and o.object_name = a.type_name and o.object_type = 'SYNONYM') then 'Y' end";
	}

	/**
	 * {@code objects}, the marks of the objects' numbers, or {@code null} to read by the owner and the names alone; and
	 * {@code queries}, the version's, for the hint and {@link #throughSynonym}.
	 */
	private static String signaturesSql(boolean inPackage, String marks, String objects, DictionaryQueries queries) {
		String byObject = objects == null ? "" : "a.object_id in (" + objects + ") and ";
		// as versionsByObject; a standalone routine's number is the routine's own, which its name adds nothing to
		String versionsOf = objects != null && queries.countsVersionsByObject() ? "object_id in (" + objects + ")"
				: inPackage ? "owner = ? and object_name = ?" : "owner = ? and object_name in (:names)";
		String hint = queries.signaturesHint();
		if (inPackage) {
			return """
					with versions as (
					  select procedure_name, count(*) as versions
					    from all_procedures
					   where :versionsOf and procedure_name in (:names)
					   group by procedure_name)
					select :hint a.object_name, a.object_id, a.overload, a.position, a.argument_name, a.data_type,
					       a.in_out, a.type_owner, a.type_name, a.type_subname, a.defaulted, a.pls_type,
					       a.data_precision, a.data_scale,
				       v.versions,
					       -- a type named through a synonym, public or private (#287): see throughSynonym
					       :through_synonym as type_through_synonym
					  from all_arguments a
					  join versions v on v.procedure_name = a.object_name
					 where :byObjecta.owner = ? and a.package_name = ? and a.object_name in (:names) and a.data_level = 0
					 order by a.object_name, a.overload nulls first, a.position
					""".replace(":versionsOf", versionsOf)
							.replace(":names", marks).replace(":hint", hint).replace(":byObject", byObject)
							.replace(":through_synonym", throughSynonym(queries));
		}
		return """
				with versions as (
				  select object_name, count(*) as versions
				    from all_procedures
				   where :versionsOf and procedure_name is null
				     and object_type in ('FUNCTION', 'PROCEDURE')
				   group by object_name)
				select :hint a.object_name, a.object_id, a.overload, a.position, a.argument_name, a.data_type,
				       a.in_out, a.type_owner, a.type_name, a.type_subname, a.defaulted, a.pls_type,
				       a.data_precision, a.data_scale,
				       v.versions,
				       -- a type named through a synonym: see throughSynonym
				       :through_synonym as type_through_synonym
				  from all_arguments a
				  join versions v on v.object_name = a.object_name
				 where :byObjecta.owner = ? and a.package_name is null and a.object_name in (:names) and a.data_level = 0
				 order by a.object_name, a.overload nulls first, a.position
				""".replace(":versionsOf", versionsOf)
						.replace(":names", marks).replace(":hint", hint).replace(":byObject", byObject)
						.replace(":through_synonym", throughSynonym(queries));
	}

	/**
	 * Whether the count of versions reads {@code ALL_PROCEDURES} by the objects' numbers too, not by the owner and
	 * the names alone: before 18c, when there are numbers. Oracle 12.2 reads that view by the owner and the names
	 * as it reads {@code ALL_ARGUMENTS} by them, the owner's every object: with a dictionary of an ERP's size, about
	 * 2,500 buffer gets for a package in a session that compares linguistically, and 3,300 for a standalone routine in
	 * either session, against about 40 by the number. From 18c on, by the owner and the names, which cost about the
	 * same on 23ai (#378). The arguments keep the owner and the names next to the number either way: a number that
	 * now belongs to another object lists no arguments, and its routines are read by their names.
	 */
	private static boolean versionsByObject(List<Long> objects, DictionaryQueries queries) {
		return !objects.isEmpty() && queries.countsVersionsByObject();
	}

	/**
	 * How many versions {@code ALL_PROCEDURES} lists of {@code routine}, in {@code packageName}, or outside a package
	 * when it is {@code null}: a version without arguments has no rows in {@code ALL_ARGUMENTS}.
	 */
	public int versionsOf(String owner, String packageName, String routine) {
		if (packageName == null) {
			return count("""
					select count(*) from all_procedures
					 where owner = ? and object_name = ? and procedure_name is null
					   and object_type in ('FUNCTION', 'PROCEDURE')
					""", owner, routine);
		}
		return count("""
				select count(*) from all_procedures
				 where owner = ? and object_name = ? and procedure_name = ?
				""", owner, packageName, routine);
	}

	/** An object's type, as {@code PACKAGE} or {@code FUNCTION}, and its status, {@code VALID} or {@code INVALID}. */
	public record ObjectStatus(String type, String status) {

		public boolean isInvalid() {
			return "INVALID".equals(status);
		}
	}

	/**
	 * The status of {@code name}, of one of {@code types}, in {@code owner}, or empty if there is none (#184, A2): a
	 * routine that failed to compile has no rows in {@code ALL_ARGUMENTS} nor in {@code ALL_PROCEDURES}, and only
	 * {@code ALL_OBJECTS} still lists it.
	 */
	public java.util.Optional<ObjectStatus> statusOf(String owner, String name, String... types) {
		List<Object> binds = new ArrayList<>(List.of(owner, name));
		binds.addAll(List.of(types));
		List<ObjectStatus> found = query(("select object_type, status from all_objects"
				+ " where owner = ? and object_name = ? and object_type in (:types)")
				.replace(":types", marks(types.length)),
				(rs, n) -> new ObjectStatus(rs.getString("object_type"), rs.getString("status")), binds.toArray());
		return found.stream().findFirst();
	}

	/** The routines of a package, by name: for the error that says which exist. */
	public List<String> routinesOf(String owner, String packageName) {
		return strings("""
				select distinct procedure_name from all_procedures
				 where owner = ? and object_name = ? and procedure_name is not null
				 order by procedure_name
				""", owner, packageName);
	}

	// ── Types ────────────────────────────────────────────────────────────────────────────────────────────

	/**
	 * One attribute of a composite, or a column of a {@code %ROWTYPE}: its position, name and type, the type's
	 * modifier, {@code REF} for a pointer to a row of an object table, or null; and a number's precision and scale, as
	 * {@code NUMBER(5,0)}, or null (#199).
	 */
	public record Attribute(int position, String name, String typeName, String typeOwner, String typePackage,
			String modifier, Integer precision, Integer scale, Integer length, String charUsed) {

		/** Without the length and its semantics, as where no declared length is checked or compared. */
		public Attribute(int position, String name, String typeName, String typeOwner, String typePackage,
				String modifier, Integer precision, Integer scale) {
			this(position, name, typeName, typeOwner, typePackage, modifier, precision, scale, null, null);
		}

		/** Whether it is an object-relational {@code REF}, a pointer to a row of an object table, not the object. */
		public boolean isRef() {
			return "REF".equals(modifier);
		}

		/** Whether it is Oracle's {@code XMLTYPE}, not carried yet (#122). */
		public boolean isXmlType() {
			return Dictionary.isXmlType(typeOwner, typePackage, typeName);
		}
	}

	/**
	 * An argument's {@code DATA_TYPE}, as {@code ALL_ARGUMENTS} gives it from 11.2.0.4 on: Oracle 11.2.0.2 XE gives
	 * {@code UNDEFINED}, with the type's owner and name, for every opaque type, {@code XMLTYPE}, {@code ANYDATA} and
	 * the others, where 11.2.0.4 gives {@code OPAQUE/XMLTYPE} for the same ones, so that each is refused as it is there
	 * (#734). An {@code UNDEFINED} without a type is in both, and is kept.
	 */
	static String argumentDataType(String dataType, String typeName) {
		return "UNDEFINED".equals(dataType) && typeName != null ? "OPAQUE/XMLTYPE" : dataType;
	}

	/**
	 * Whether a type is Oracle's {@code XMLTYPE}: {@code SYS}'s, which the dictionary names through its public
	 * synonym, as {@code PUBLIC}'s.
	 */
	static boolean isXmlType(String owner, String container, String name) {
		return "XMLTYPE".equals(name) && container == null && ("SYS".equals(owner) || "PUBLIC".equals(owner));
	}

	private static Integer integerOrNull(java.sql.ResultSet rs, String column) throws SQLException {
		int value = rs.getInt(column);
		return rs.wasNull() ? null : value;
	}

	/**
	 * What a collection holds: its element's owner, package and name, as the dictionary lists them, and modifier;
	 * {@code precision} and {@code scale}, a scalar element's, as an INTERVAL DAY(3) TO SECOND(2)'s (#199); and
	 * {@code length} and {@code charUsed}, a text's or a {@code RAW}'s declared length and its semantics (#458).
	 */
	public record Element(String owner, String packageName, String name, String modifier, Integer precision,
			Integer scale, Integer length, String charUsed) {

		/** Without a declared length, as an OBJECT's or a number's. */
		public Element(String owner, String packageName, String name, String modifier, Integer precision,
				Integer scale) {
			this(owner, packageName, name, modifier, precision, scale, null, null);
		}

		public Element(String owner, String packageName, String name, String modifier) {
			this(owner, packageName, name, modifier, null, null);
		}

		/** Whether the collection holds object-relational {@code REF}s, pointers to rows, not the objects. */
		public boolean isRef() {
			return "REF".equals(modifier);
		}

		/** Whether the collection holds Oracle's {@code XMLTYPE}, not carried yet (#122). */
		public boolean isXmlType() {
			return Dictionary.isXmlType(owner, packageName, name);
		}
	}

	/**
	 * What the dictionary says of a collection, in one query: its element, whose name is the element's type name as
	 * the dictionary spells it, even a scalar's, as {@code TIMESTAMP(6) WITH TIME ZONE}; and its {@code INDEX BY}, as
	 * {@code PLS_INTEGER}, or {@code null}, as a collection of the schema always is.
	 */
	public record CollectionOf(Element element, String indexBy) {
	}

	/**
	 * The typecode of each of {@code types}, as {@code OBJECT} or {@code COLLECTION}, of {@code packageName} or, when
	 * it is {@code null}, of the schema, in a query per {@value RoutineSignatures#NAMES_PER_QUERY} names (#169). A type
	 * that is not there is left out. Before 18c, a package's are read through the indexes of its types, not the whole
	 * of {@code TYPE$} (#360), by a hint that depends on the text of 12.2's view and of this query: see
	 * {@code TYPES_BY_PACKAGE}.
	 */
	public Map<String, String> typecodesOf(String owner, String packageName, Collection<String> types) {
		if (packageName != null && !dialect().hasPlsqlTypeViews()) {
			return typecodesFromArguments(owner, packageName, types);
		}
		Map<String, String> typecodes = new HashMap<>();
		for (List<String> chunk : chunks(types)) {
			List<Object> binds = new ArrayList<>(List.of(owner));
			if (packageName != null) {
				binds.add(packageName);
			}
			binds.addAll(chunk);
			query((packageName != null
					// before 18c, through the indexes of the package's types, not the whole of TYPE$ (#360): the
					// hint names a block of the view as 12.2 numbers it in this query, see TYPES_BY_PACKAGE
					? "select " + queries().hinted(TYPES_BY_PACKAGE) + " type_name, typecode from all_plsql_types"
							+ " where owner = ? and package_name = ? and type_name in (:names)"
					: "select type_name, typecode from all_types where owner = ? and type_name in (:names)")
					.replace(":names", marks(chunk.size())), (rs, n) -> {
						if (rs.getString("typecode") != null) {
							typecodes.put(rs.getString("type_name"), rs.getString("typecode"));
						}
						return null;
					}, binds.toArray());
		}
		return typecodes;
	}

	/**
	 * The attributes of each of {@code types}, of one kind, in order, each from the view the dictionary keeps them in:
	 * an {@code OBJECT}'s in {@code ALL_TYPE_ATTRS}, a {@code RECORD}'s in {@code ALL_PLSQL_TYPE_ATTRS}, a
	 * {@code %ROWTYPE}'s as its table's columns, in a query per {@value RoutineSignatures#NAMES_PER_QUERY} names. An
	 * invisible column has no {@code COLUMN_ID}, and PL/SQL leaves it out of a {@code %ROWTYPE}. An {@code OBJECT}
	 * only references schema-level types, so its attributes have no package. A type that is not there is left out.
	 * Before 18c, a {@code RECORD}'s are read through the indexes of the package's types, not the whole of
	 * {@code TYPE$} (#360), by hints that depend on the text of 12.2's view and of this query: see
	 * {@code TYPES_BY_PACKAGE}. A text's and a {@code RAW}'s declared length comes with its semantics (#431), measured
	 * on 23ai: {@code LENGTH} in {@code ALL_TYPE_ATTRS} and {@code ALL_PLSQL_TYPE_ATTRS}, in its own semantics, 10 for a
	 * {@code VARCHAR2(10 CHAR)}; {@code CHAR_LENGTH} in {@code ALL_TAB_COLUMNS}, whose {@code DATA_LENGTH} counts bytes,
	 * 40 for it in AL32UTF8, but for a {@code RAW}, whose {@code CHAR_LENGTH} is 0.
	 */
	public Map<String, List<Attribute>> attributesOf(CompositeType.Kind kind, String owner, String packageName,
			Collection<String> types) {
		if (kind == CompositeType.Kind.PLSQL_RECORD && !dialect().hasPlsqlTypeViews()) {
			return requireRowtypesNamed(recordFieldsFromArguments(owner, packageName, types), owner, packageName);
		}
		Map<String, List<Attribute>> attributes = new HashMap<>();
		for (List<String> chunk : chunks(types)) {
			List<Object> binds = new ArrayList<>(List.of(owner));
			if (kind == CompositeType.Kind.PLSQL_RECORD) {
				binds.add(packageName);
			}
			binds.addAll(chunk);
			String sql = switch (kind) {
				case OBJECT -> """
						select type_name, attr_no, attr_name, attr_type_name, attr_type_owner,
						       null as attr_type_package, attr_type_mod, precision as attr_precision, scale as attr_scale,
						       length as attr_length, char_used as attr_char_used
						  from all_type_attrs
						 where owner = ? and type_name in (:names)
						 order by type_name, attr_no
						""";
				// before 18c, through the indexes of the package's types, not the whole of TYPE$ (#360): the hints
				// name blocks of the view as 12.2 numbers them in this query, see TYPE_ATTRS_BY_PACKAGE
				case PLSQL_RECORD -> """
						select :hint type_name, attr_no, attr_name, attr_type_name, attr_type_owner, attr_type_package,
						       attr_type_mod, precision as attr_precision, scale as attr_scale, length as attr_length,
						       char_used as attr_char_used
						  from all_plsql_type_attrs
						 where owner = ? and package_name = ? and type_name in (:names)
						 order by type_name, attr_no
						""".replace(":hint", queries().hinted(TYPE_ATTRS_BY_PACKAGE));
				case ROWTYPE -> """
						select table_name as type_name, column_id as attr_no, column_name as attr_name,
						       data_type as attr_type_name, data_type_owner as attr_type_owner,
						       null as attr_type_package, data_type_mod as attr_type_mod,
						       data_precision as attr_precision, data_scale as attr_scale,
						       case when data_type = 'RAW' then data_length when char_used is not null then char_length
						       end as attr_length, char_used as attr_char_used
						  from all_tab_columns
						 where owner = ? and table_name in (:names) and column_id is not null
						 order by table_name, column_id
						""";
			};
			query(sql.replace(":names", marks(chunk.size())), (rs, n) -> attributes
					.computeIfAbsent(rs.getString("type_name"), k -> new ArrayList<>())
					.add(new Attribute(rs.getInt("attr_no"), rs.getString("attr_name"), rs.getString("attr_type_name"),
							rs.getString("attr_type_owner"), rs.getString("attr_type_package"),
							rs.getString("attr_type_mod"), integerOrNull(rs, "attr_precision"),
							integerOrNull(rs, "attr_scale"), integerOrNull(rs, "attr_length"),
							rs.getString("attr_char_used"))), binds.toArray());
		}
		// only before 19c, as on 12.2 and 18c, ALL_PLSQL_TYPE_ATTRS names a cursor's columns ATTR_1, ATTR_2... (#347)
		if (kind == CompositeType.Kind.PLSQL_RECORD && attributes.entrySet().stream()
				.anyMatch(type -> type.getKey().endsWith(ROWTYPE_SUFFIX) && unnamedColumns(type.getValue()))) {
			attributes.replaceAll((type, columns) -> type.endsWith(ROWTYPE_SUFFIX) && unnamedColumns(columns)
					? cursorColumnsNamed(owner, packageName, columns) : columns);
		}
		return attributes;
	}

	/** Whether a cursor's columns are named as Oracle 12.2's dictionary names them: {@code ATTR_1}, {@code ATTR_2}... */
	private static boolean unnamedColumns(List<Attribute> columns) {
		return !columns.isEmpty() && columns.stream().allMatch(c -> c.name().equals("ATTR_" + c.position()));
	}

	/**
	 * A cursor's {@code columns}, which {@code ALL_PLSQL_TYPE_ATTRS} names {@code ATTR_1}, {@code ATTR_2}... before 19c,
	 * as on Oracle 12.2 and 18c (#347), named as the fields of the unnamed RECORDs of its shape and of no table's in the
	 * arguments of its package, an argument or a RECORD's field at any depth: {@code ALL_ARGUMENTS} lists those fields
	 * by their names, one level down, on 12.2 (#350). On 18c, it lists a composite argument in one row, without its
	 * fields, so the columns keep their names there (#347). When no routine of the package takes or returns one, as
	 * for a RECORD only a block names, or two name their fields otherwise, they keep the names the dictionary gives,
	 * which the binding refuses.
	 */
	private List<Attribute> cursorColumnsNamed(String owner, String packageName, List<Attribute> columns) {
		List<Field> types = columns.stream().map(c -> new Field(null, FieldType.ofAttribute(c.typeName(), c.typeOwner(),
				c.length(), c.precision(), c.scale(), c.charUsed()))).toList();
		Set<List<String>> names = namesIn(owner, packageName, types);
		// another package's cursor, which its own routines do not take: named by the routines of the packages that do,
		// whose arguments ALL_ARGUMENTS lists with their fields (#382)
		if (names.isEmpty()) {
			ObjectName own = new ObjectName(owner, packageName);
			for (ObjectName namer : namers) {
				if (!namer.equals(own)) {
					names.addAll(namesIn(namer.owner(), namer.name(), types));
				}
			}
		}
		if (names.size() != 1) {
			return columns;
		}
		List<String> named = names.iterator().next();
		List<Attribute> renamed = new ArrayList<>();
		for (int i = 0; i < columns.size(); i++) {
			Attribute c = columns.get(i);
			renamed.add(new Attribute(c.position(), named.get(i), c.typeName(), c.typeOwner(), c.typePackage(),
					c.modifier(), c.precision(), c.scale(), c.length(), c.charUsed()));
		}
		return renamed;
	}

	/**
	 * The names that the arguments of {@code packageName}'s routines, of exactly {@code types} (#429), give a cursor's
	 * columns: the fields of the unnamed RECORDs of its shape and of no table's, an argument or a RECORD's field at any
	 * depth (#350).
	 */
	private Set<List<String>> namesIn(String owner, String packageName, List<Field> types) {
		List<List<Field>> ofItsShape = unnamedRecordFields(owner, packageName).values().stream()
				.filter(fields -> typesMatch(fields, types) == FieldType.Match.SAME).toList();
		Set<List<String>> names = namesOf(ofItsShape);
		if (names.size() > 1) {
			// a table's %ROWTYPE of the same types, which #351 binds as the table, names its fields otherwise: the
			// tables are read only then, as they cost a query that, measured on 12.2, takes 156 ms parsed and 33 ms
			// after (#350)
			Map<ObjectName, List<Field>> tables = dependedTables(owner, Set.of(packageName));
			names = namesOf(ofItsShape.stream().filter(fields -> tables.values().stream()
					.allMatch(table -> shapeMatch(fields, table) == FieldType.Match.DIFFERENT)).toList());
		}
		return names;
	}

	/** The names of each of {@code fieldLists}, in their order, each once. */
	private static Set<List<String>> namesOf(List<List<Field>> fieldLists) {
		Set<List<String>> names = new LinkedHashSet<>();
		fieldLists.forEach(fields -> names.add(fields.stream().map(Field::name).toList()));
		return names;
	}

	/**
	 * The fields of each RECORD the dictionary does not name in the arguments of {@code packageName}'s routines, at any
	 * depth, as a {@code %ROWTYPE} before 18c: an argument, or a RECORD's field, as {@code ALL_ARGUMENTS} expands a
	 * composite, its attributes one level down (#350). Keyed by routine, overload and sequence.
	 */
	private Map<List<String>, List<Field>> unnamedRecordFields(String owner, String packageName) {
		DictionaryQueries queries = queries();
		// by the package's object id, as the signatures are (#354): by owner and name, ALL_ARGUMENTS reads every object
		// of the owner's schema; with the id in the same query, the whole dictionary's arguments, measured on 12.2
		List<Long> found = new ArrayList<>();
		query("select object_id from all_objects where owner = ? and object_name = ? and object_type = 'PACKAGE'",
				(rs, n) -> found.add(rs.getLong(1)), owner, packageName);
		if (found.isEmpty()) {
			return Map.of();
		}
		long packageId = found.get(0);
		Map<List<String>, List<Field>> fields = new LinkedHashMap<>();
		// the unnamed RECORD open at each level, of the routine's version being read: its rows follow it, preorder
		Map<Integer, List<String>> open = new HashMap<>();
		query("""
				select :hint a.object_name, a.overload, a.sequence, a.data_level, a.argument_name, a.data_type,
				       a.type_owner, a.type_name, a.type_subname, a.data_length, a.data_precision, a.data_scale,
				       a.char_length, a.char_used
				  from all_arguments a
				 where a.object_id = ?
				 order by a.object_name, a.overload nulls first, a.sequence
				""".replace(":hint", queries.serialHint()), (rs, n) -> {
					int level = rs.getInt("data_level");
					open.keySet().removeIf(openLevel -> openLevel >= level);
					List<String> parent = open.get(level - 1);
					if (parent != null) {
						fields.get(parent).add(new Field(rs.getString("argument_name"), argumentType(rs)));
					}
					if ("PL/SQL RECORD".equals(rs.getString("data_type")) && rs.getString("type_name") == null
							&& rs.getString("type_subname") == null) {
						List<String> key = List.of(rs.getString("object_name"), String.valueOf(rs.getString("overload")),
								String.valueOf(rs.getInt("sequence")));
						open.put(level, key);
						fields.put(key, new ArrayList<>());
					}
					return null;
				}, packageId);
		return fields;
	}

	/**
	 * What each of {@code collections} holds, of {@code packageName} or, when it is {@code null}, of the schema, in a
	 * query per {@value RoutineSignatures#NAMES_PER_QUERY} names. A collection that is not there is left out. Before
	 * 18c, a package's are read through the index of its collections, not the whole of {@code COLLECTION$} (#360), by
	 * hints that depend on the text of 12.2's view and of this query: see {@code TYPES_BY_PACKAGE}. A text's and a
	 * {@code RAW}'s declared length comes with its semantics (#458), measured on 26ai and 12.2: {@code LENGTH} in its
	 * own semantics in both views, 3 for a {@code VARCHAR2(3 CHAR)} and an {@code NVARCHAR2(3)}, as {@code ALL_TYPE_ATTRS}
	 * gives an attribute's; {@code CHAR_USED} {@code C} for an {@code NVARCHAR2}, {@code B} for a {@code RAW}.
	 */
	public Map<String, CollectionOf> collectionsOf(String owner, String packageName, Collection<String> collections) {
		if (packageName != null && !dialect().hasPlsqlTypeViews()) {
			return requireKeysKnown(collectionsFromArguments(owner, packageName, collections), owner, packageName);
		}
		Map<String, CollectionOf> found = new HashMap<>();
		for (List<String> chunk : chunks(collections)) {
			List<Object> binds = new ArrayList<>(List.of(owner));
			if (packageName != null) {
				binds.add(packageName);
			}
			binds.addAll(chunk);
			query((packageName != null
					// before 18c, through the index of the package's collections, not the whole of COLLECTION$ (#360):
					// the hints name blocks of the view as 12.2 numbers them in this query, see COLL_TYPES_BY_PACKAGE
					? """
							select :hint type_name, elem_type_owner, elem_type_package, elem_type_name, elem_type_mod,
							       index_by, upper_bound, precision, scale, length, char_used
							  from all_plsql_coll_types
							 where owner = ? and package_name = ? and type_name in (:names)
							""".replace(":hint", queries().hinted(COLL_TYPES_BY_PACKAGE))
					: """
							select type_name, elem_type_owner, null as elem_type_package, elem_type_name, elem_type_mod,
							       null as index_by, null as upper_bound, precision, scale, length, char_used
							  from all_coll_types
							 where owner = ? and type_name in (:names)
							""").replace(":names", marks(chunk.size())), (rs, n) -> found.put(rs.getString("type_name"),
					new CollectionOf(new Element(rs.getString("elem_type_owner"), rs.getString("elem_type_package"),
							rs.getString("elem_type_name"), rs.getString("elem_type_mod"), integerOrNull(rs, "precision"),
							integerOrNull(rs, "scale"), integerOrNull(rs, "length"), rs.getString("char_used")),
							indexByOf(rs.getString("index_by"), integerOrNull(rs, "upper_bound")))),
					binds.toArray());
		}
		return found;
	}

	// ── A package's types from its routines' arguments (#451) ─────────────────────────────────────────

	/**
	 * What {@link CollectionOf#indexBy} holds for an {@code INDEX BY} read from {@code ALL_ARGUMENTS}, which lists an
	 * {@code INDEX BY PLS_INTEGER} and an {@code INDEX BY VARCHAR2} alike, as {@code PL/SQL TABLE}, without its key,
	 * before PL/SQL tells it ({@link #keysOf}).
	 */
	public static final String UNKNOWN_KEY = "?";

	/**
	 * A package type as a routine's arguments list it, before 18c: the row of the argument, or of a field or an element
	 * at any depth, whose type it is, and its fields, or its element, as the rows one level down that follow it
	 * (#451). Oracle's Database Reference, 12.2: "If the function return or argument is a composite type, this view
	 * will have one row for each attribute of the composite type. Attributes are recursively expanded if they are
	 * composite", the rows in a preorder walk; from 18c on, "this view displays only one row for an argument that is a
	 * composite type". Oracle 11.2 lists them as 12.2 does, measured by #453.
	 */
	record ArgumentNode(String name, String dataType, String plsType, String typeOwner, String typeName,
			String typeSubname, Integer dataLength, Integer precision, Integer scale, Integer charLength,
			String charUsed, List<ArgumentNode> children) {

		/** Its type as a field of a {@code %ROWTYPE} or a column compares, as {@link FieldType} does. */
		Field asField() {
			return new Field(name, FieldType.ofArgument(dataType, dataLength, precision, scale, charLength, charUsed,
					typeOwner, typeName));
		}
	}

	/**
	 * Each of {@code types}, of {@code packageName}, as the first routine's argument that takes it lists it: a routine
	 * that takes none does not describe it, and it is left out (#451). Two queries, and one more for each routine:
	 * the rows that name the types, wherever they are, and each routine's rows, by its object id.
	 */
	private Map<String, ArgumentNode> packageTypesFromArguments(String owner, String packageName,
			Collection<String> types) {
		Map<String, List<Object>> anchors = new LinkedHashMap<>();
		for (List<String> chunk : chunks(types)) {
			List<Object> binds = new ArrayList<>(List.of(owner, packageName));
			binds.addAll(chunk);
			// the package's own name, not a synonym's: the views of a package's types answer for a package alone
			query("""
					select a.type_subname, a.object_id, a.subprogram_id, a.overload, a.sequence
					  from all_arguments a
					 where a.type_owner = ? and a.type_name = ? and a.type_subname in (:names)
					   and exists (select 1 from all_objects o
					                where o.owner = a.type_owner and o.object_name = a.type_name
					                  and o.object_type = 'PACKAGE')
					 order by a.object_id, a.subprogram_id, a.overload nulls first, a.sequence
					""".replace(":names", marks(chunk.size())), (rs, n) -> anchors.putIfAbsent(rs.getString(1),
					java.util.Arrays.asList(rs.getLong(2), rs.getInt(3), rs.getString(4), rs.getInt(5))),
					binds.toArray());
		}
		// a package of another schema that the routines take only through a synonym of it, public or private, or a
		// synonym of that synonym: ALL_ARGUMENTS names the type by the synonym (#287)
		List<String> missing = types.stream().filter(type -> !anchors.containsKey(type)).distinct().toList();
		if (!missing.isEmpty() && isPackage(owner, packageName)) {
			for (ObjectName synonym : synonymsOf(new ObjectName(owner, packageName))) {
				packagesBehindSynonyms.put(synonym, new ObjectName(owner, packageName));
				List<String> stillMissing = missing.stream().filter(type -> !anchors.containsKey(type)).toList();
				if (stillMissing.isEmpty()) {
					break;
				}
				List<Object> binds = new ArrayList<>(List.of(synonym.owner(), synonym.name()));
				binds.addAll(stillMissing);
				query("""
						select type_subname, object_id, subprogram_id, overload, sequence
						  from all_arguments
						 where type_owner = ? and type_name = ? and type_subname in (:names)
						 order by object_id, subprogram_id, overload nulls first, sequence
						""".replace(":names", marks(stillMissing.size())), (rs, n) -> anchors.putIfAbsent(
						rs.getString(1), java.util.Arrays.asList(rs.getLong(2), rs.getInt(3), rs.getString(4),
								rs.getInt(5))), binds.toArray());
			}
		}
		Map<List<Object>, Map<Integer, ArgumentNode>> routines = new HashMap<>();
		Map<String, ArgumentNode> found = new LinkedHashMap<>();
		anchors.forEach((type, anchor) -> {
			Map<Integer, ArgumentNode> nodes = routines.computeIfAbsent(anchor.subList(0, 3),
					routine -> argumentNodes((Long) routine.get(0), (Integer) routine.get(1), (String) routine.get(2)));
			ArgumentNode node = nodes.get((Integer) anchor.get(3));
			if (node != null) {
				found.put(type, node);
			}
		});
		return found;
	}

	/**
	 * The packages behind the synonyms a package type was read through, by synonym: a type the arguments name through
	 * one, as a field's or an element's, is spelled by its package, as the views spell it (#451).
	 */
	private final Map<ObjectName, ObjectName> packagesBehindSynonyms = new HashMap<>();

	/** Whether {@code owner}.{@code name} is a package, not a synonym of one. */
	private boolean isPackage(String owner, String name) {
		return !query("select 1 from all_objects where owner = ? and object_name = ? and object_type = 'PACKAGE'",
				(rs, n) -> 1, owner, name).isEmpty();
	}

	/**
	 * The synonyms of {@code target}, public and private, and the synonyms of those, a few levels down, as Oracle
	 * resolves a synonym of a synonym: only where a package type is read from the arguments, and none of them took it
	 * by its package's own name (#451).
	 */
	private List<ObjectName> synonymsOf(ObjectName target) {
		Set<ObjectName> synonyms = new LinkedHashSet<>();
		List<ObjectName> level = List.of(target);
		for (int depth = 0; depth < 4 && !level.isEmpty(); depth++) {
			List<ObjectName> next = new ArrayList<>();
			for (ObjectName of : level) {
				query("select owner, synonym_name from all_synonyms where table_owner = ? and table_name = ?",
						(rs, n) -> {
							ObjectName synonym = new ObjectName(rs.getString(1), rs.getString(2));
							if (synonyms.add(synonym)) {
								next.add(synonym);
							}
							return null;
						}, of.owner(), of.name());
			}
			level = next;
		}
		return List.copyOf(synonyms);
	}

	/**
	 * The argument rows of one version of a routine, as the nodes of their trees, by their {@code SEQUENCE}: a row's
	 * parent is the last row one level up before it.
	 */
	private Map<Integer, ArgumentNode> argumentNodes(long objectId, int subprogramId, String overload) {
		List<ArgumentRow> rows = new ArrayList<>();
		query("""
				select :hint sequence, data_level, argument_name, data_type, pls_type, type_owner, type_name,
				       type_subname, data_length, data_precision, data_scale, char_length, char_used
				  from all_arguments
				 where object_id = ? and subprogram_id = ? and nvl(overload, '0') = nvl(?, '0')
				 order by sequence
				""".replace(":hint", queries().serialHint()), (rs, n) -> {
					int level = rs.getInt("data_level");
					ArgumentNode node = new ArgumentNode(rs.getString("argument_name"),
							argumentDataType(rs.getString("data_type"), rs.getString("type_name")),
							rs.getString("pls_type"), rs.getString("type_owner"), rs.getString("type_name"),
							rs.getString("type_subname"), integerOrNull(rs, "data_length"),
							integerOrNull(rs, "data_precision"), integerOrNull(rs, "data_scale"),
							integerOrNull(rs, "char_length"), rs.getString("char_used"), new ArrayList<>());
					rows.add(new ArgumentRow(rs.getInt("sequence"), level, node));
					return null;
				}, objectId, subprogramId, overload);
		return treeOf(rows);
	}

	/** A row of {@code ALL_ARGUMENTS}: its {@code SEQUENCE}, its {@code DATA_LEVEL}, and its node. */
	record ArgumentRow(int sequence, int level, ArgumentNode node) {
	}

	/**
	 * {@code rows}, one version of a routine's, in their {@code SEQUENCE}, linked as the trees they walk in preorder: a
	 * row's parent is the last row one level up before it, and a row of level 0 starts an argument's tree. Each node
	 * by its {@code SEQUENCE}.
	 */
	static Map<Integer, ArgumentNode> treeOf(List<ArgumentRow> rows) {
		Map<Integer, ArgumentNode> nodes = new LinkedHashMap<>();
		Map<Integer, ArgumentNode> open = new HashMap<>();
		for (ArgumentRow row : rows) {
			open.keySet().removeIf(openLevel -> openLevel >= row.level());
			ArgumentNode parent = open.get(row.level() - 1);
			if (parent != null) {
				parent.children().add(row.node());
			}
			open.put(row.level(), row.node());
			nodes.put(row.sequence(), row.node());
		}
		return nodes;
	}

	/**
	 * Every type of {@code packageName} with its typecode, by name: from {@code ALL_PLSQL_TYPES}, a cursor's
	 * {@code %ROWTYPE} included; before 12.1, which lacks it, the types its routines' arguments name, at any depth,
	 * read as {@link #typecodesFromArguments} reads them, a type no routine takes left out (#706).
	 */
	public Map<String, String> packageTypecodes(String owner, String packageName) {
		Map<String, String> typecodes = new java.util.TreeMap<>();
		if (dialect().hasPlsqlTypeViews()) {
			query("select type_name, typecode from all_plsql_types where owner = ? and package_name = ?",
					(rs, n) -> typecodes.put(rs.getString(1), rs.getString(2)), owner, packageName);
			return typecodes;
		}
		List<String> named = new ArrayList<>();
		query("select distinct type_subname from all_arguments where type_owner = ? and type_name = ?"
				+ " and type_subname is not null", (rs, n) -> named.add(rs.getString(1)), owner, packageName);
		typecodes.putAll(typecodesFromArguments(owner, packageName, named));
		return typecodes;
	}

	/** The typecodes {@link #typecodesOf} reads, of a package's types, from its routines' arguments (#451). */
	public Map<String, String> typecodesFromArguments(String owner, String packageName, Collection<String> types) {
		Map<String, String> typecodes = new HashMap<>();
		packageTypesFromArguments(owner, packageName, types).forEach((type, node) -> typecodes.put(type,
				"PL/SQL RECORD".equals(node.dataType()) ? "PL/SQL RECORD" : "COLLECTION"));
		return typecodes;
	}

	/**
	 * The fields {@link #attributesOf} reads of a package's RECORDs, from its routines' arguments, spelled as
	 * {@code ALL_PLSQL_TYPE_ATTRS} spells them (#451). A field of a table's {@code %ROWTYPE}, which the arguments do not
	 * name, is named by its table as an argument is (#351): the one the package depends on whose columns are its
	 * fields; without one, its type is {@code null}.
	 */
	public Map<String, List<Attribute>> recordFieldsFromArguments(String owner, String packageName,
			Collection<String> records) {
		Map<String, List<Attribute>> attributes = new HashMap<>();
		Map<ObjectName, List<Field>> tables = new LinkedHashMap<>();
		boolean[] tablesRead = { false };
		packageTypesFromArguments(owner, packageName, records).forEach((type, node) -> {
			if (!"PL/SQL RECORD".equals(node.dataType())) {
				return;
			}
			List<Attribute> fields = new ArrayList<>();
			for (ArgumentNode field : node.children()) {
				Spelled spelled = spelled(field, owner, packageName, tables, tablesRead);
				fields.add(new Attribute(fields.size() + 1, field.name(), spelled.name(), spelled.owner(),
						spelled.packageName(), spelled.modifier(), spelled.precision(), spelled.scale(),
						spelled.length(), spelled.charUsed()));
			}
			attributes.put(type, fields);
		});
		return attributes;
	}

	/**
	 * What {@link #collectionsOf} reads of a package's collections, from its routines' arguments, spelled as
	 * {@code ALL_PLSQL_COLL_TYPES} spells it (#451): an {@code INDEX BY}'s key is {@link #UNKNOWN_KEY}, which they do
	 * not give, nor a {@code VARRAY}'s limit. An element of a table's {@code %ROWTYPE} is named as a field is.
	 */
	public Map<String, CollectionOf> collectionsFromArguments(String owner, String packageName,
			Collection<String> collections) {
		Map<String, CollectionOf> found = new HashMap<>();
		Map<ObjectName, List<Field>> tables = new LinkedHashMap<>();
		boolean[] tablesRead = { false };
		Map<String, ArgumentNode> indexBy = new LinkedHashMap<>();
		packageTypesFromArguments(owner, packageName, collections).forEach((type, node) -> {
			if ("PL/SQL RECORD".equals(node.dataType()) || node.children().isEmpty()) {
				return;
			}
			Spelled element = spelled(node.children().get(0), owner, packageName, tables, tablesRead);
			found.put(type, new CollectionOf(new Element(element.owner(), element.packageName(), element.name(),
					element.modifier(), element.precision(), element.scale(), element.length(), element.charUsed()),
					"PL/SQL TABLE".equals(node.dataType()) ? UNKNOWN_KEY : null));
			if ("PL/SQL TABLE".equals(node.dataType())) {
				indexBy.put(type, node);
			}
		});
		if (!indexBy.isEmpty()) {
			Map<String, String> keys = keysOf(owner, packageName, indexBy);
			keys.forEach((type, key) -> found.computeIfPresent(type,
					(name, collection) -> new CollectionOf(collection.element(), key)));
		}
		return found;
	}

	/**
	 * The keys of {@code indexBy}, a package's {@code INDEX BY} types, as {@code ALL_PLSQL_COLL_TYPES} spells them,
	 * {@code BINARY_INTEGER} or {@code VARCHAR2(n)}, asked of PL/SQL in one block, as Oracle 11.2's dictionary does not
	 * give them (#679). A key no number converts to, {@code 'A'}, deleted from a variable of the type raises
	 * {@code VALUE_ERROR} if its key is a number, and nothing if it is a text: measured on 11.2.0.2 XE, 11.2.0.4 EE and
	 * 12.2, against {@code ALL_PLSQL_COLL_TYPES}, for every key PL/SQL takes, {@code PLS_INTEGER},
	 * {@code BINARY_INTEGER}, their subtypes, {@code VARCHAR2}, {@code STRING}, {@code LONG}, a subtype and a column's
	 * {@code %TYPE}. A text's length, in bytes, or in characters as {@code CHAR} says, is the longest key an element
	 * takes, found by halves, where its element takes a {@code NULL}: assigning, unlike {@code DELETE}, checks it. A
	 * variable of the type runs nothing of the package, whose initialization only its variables and routines run.
	 */
	private Map<String, String> keysOf(String owner, String packageName, Map<String, ArgumentNode> indexBy) {
		StringBuilder block = new StringBuilder("declare r varchar2(32767); begin\n");
		List<String> types = new ArrayList<>(indexBy.keySet());
		for (String type : types) {
			ArgumentNode element = indexBy.get(type).children().get(0);
			// what takes a NULL: an element; a RECORD's first field; nothing for an INDEX BY, which takes none
			ArgumentNode first = element.children().isEmpty() ? null : element.children().get(0);
			String held = "PL/SQL RECORD".equals(element.dataType())
					? first != null && !takesNoNull(first) ? "t(k)." + quoted(first.name()) + " := null; " : null
					: takesNoNull(element) ? null : "t(k) := null; ";
			block.append("  declare t ").append(quoted(owner)).append('.').append(quoted(packageName)).append('.')
					.append(quoted(type)).append("; k varchar2(32767); key varchar2(64); lo pls_integer := 0;"
							+ " hi pls_integer := 32767; mid pls_integer; b pls_integer; m pls_integer; c varchar2(4);\n");
			block.append(held == null ? "" : "    function fits(k varchar2) return boolean is begin " + held
					+ "t.delete; return true; exception when value_error then return false; end;\n");
			block.append("  begin\n    begin t.delete('A'); key := 'VARCHAR2';"
					+ " exception when value_error then key := 'BINARY_INTEGER'; end;\n");
			if (held != null) {
				block.append("    if key = 'VARCHAR2' then\n"
						+ "      while lo < hi loop mid := trunc((lo + hi + 1) / 2);"
						+ " if fits(rpad('A', mid, 'A')) then lo := mid; else hi := mid - 1; end if; end loop;\n"
						// in the database's character set: UNISTR gives NVARCHAR2, of the national one
						+ "      c := to_char(unistr('\\00e7')); b := lengthb(c); m := least(lo, trunc(32767 / b));\n"
						+ "      if lo > 0 then key := 'VARCHAR2(' || lo || case when b > 1 and m * b > lo"
						+ " and fits(rpad(c, m, c)) then ' CHAR' end || ')'; end if;\n"
						+ "    end if;\n");
			}
			block.append("    r := r || key || ';';\n  end;\n");
		}
		block.append("  ? := r;\nend;");
		String sql = block.toString();
		try (java.sql.CallableStatement statement = connection.prepareCall(sql)) {
			statement.registerOutParameter(1, java.sql.Types.VARCHAR);
			statement.execute();
			String[] keys = statement.getString(1).split(";");
			Map<String, String> found = new LinkedHashMap<>();
			for (int i = 0; i < types.size(); i++) {
				found.put(types.get(i), keys[i]);
			}
			return found;
		} catch (SQLException e) {
			throw new SqlFailure(sql, e, PlsqlFailure.Phase.DICTIONARY);
		} catch (io.github.rponte.penitent.internal.driver.DriverFailure e) {
			throw e.ofCall("reading the dictionary", sql, PlsqlFailure.Phase.DICTIONARY);
		}
	}

	/** Whether a {@code NULL} cannot be assigned to {@code node}: a RECORD or an {@code INDEX BY}. */
	private static boolean takesNoNull(ArgumentNode node) {
		return "PL/SQL RECORD".equals(node.dataType()) || "PL/SQL TABLE".equals(node.dataType());
	}

	/** {@code name}, as PL/SQL quotes it. */
	private static String quoted(String name) {
		return "\"" + name.replace("\"", "\"\"") + "\"";
	}

	/**
	 * {@code fields}, read from the arguments, where each field of a table's {@code %ROWTYPE} is named by its table;
	 * one that is not, a cursor's or one no table the package depends on has the columns of, is refused: Oracle 11.2's
	 * dictionary names neither, and has no list of a package's cursors (#451).
	 */
	static Map<String, List<Attribute>> requireRowtypesNamed(Map<String, List<Attribute>> fields, String owner,
			String packageName) {
		fields.forEach((type, attributes) -> attributes.stream().filter(field -> field.typeName() == null).findFirst()
				.ifPresent(field -> {
					throw new PlsqlMappingException(field.name() + " of " + owner + "." + packageName + "." + type
							+ " is a %ROWTYPE whose table or cursor Oracle 11.2's dictionary does not name, and no"
							+ " table or view the package depends on has its columns: declare it as a table's"
							+ " %ROWTYPE or a RECORD the package declares, or use Oracle 12c or later");
				}));
		return fields;
	}

	/**
	 * {@code collections}, read from the arguments, without an {@code INDEX BY} whose key PL/SQL did not tell
	 * ({@link #keysOf}), {@code PLS_INTEGER} or {@code VARCHAR2}, which reading and sending it needs, as a {@code List}
	 * or a {@code Map} of its keys; nor an element of a {@code %ROWTYPE} whose table it does not name (#451, #679).
	 */
	static Map<String, CollectionOf> requireKeysKnown(Map<String, CollectionOf> collections, String owner,
			String packageName) {
		collections.forEach((type, collection) -> {
			String name = owner + "." + packageName + "." + type;
			if (UNKNOWN_KEY.equals(collection.indexBy())) {
				throw new PlsqlMappingException(name + " is an INDEX BY, and Oracle 11.2's dictionary does not say"
						+ " its key's type, PLS_INTEGER or VARCHAR2, which reading or sending it needs: declare a"
						+ " nested table, TABLE OF, or use Oracle 12c or later");
			}
			if (collection.element().name() == null) {
				throw new PlsqlMappingException(name + " is a collection of a %ROWTYPE whose table or cursor Oracle"
						+ " 11.2's dictionary does not name, and no table or view the package depends on has its"
						+ " columns: declare it of a table's %ROWTYPE or of a RECORD the package declares, or use Oracle"
						+ " 12c or later");
			}
		});
		return collections;
	}

	/** A field's or an element's type as the views of a package's types spell it. */
	private record Spelled(String name, String owner, String packageName, String modifier, Integer precision,
			Integer scale, Integer length, String charUsed) {
	}

	/**
	 * {@code node}'s type as {@code ALL_PLSQL_TYPE_ATTRS} and {@code ALL_PLSQL_COLL_TYPES} spell it, measured on 12.2
	 * against them (#451): a named type by its owner, its package and its name; {@code BINARY_INTEGER} as
	 * {@code PL/SQL BINARY INTEGER}, or {@code PL/SQL PLS INTEGER} for a {@code PLS_INTEGER}; a timestamp with a time
	 * zone as {@code TIMESTAMP WITH TZ} or {@code TIMESTAMP WITH LOCAL TZ}, its fraction as the scale, where the
	 * arguments give it as the precision; a {@code NUMBER}'s scale 0, which they leave empty; a text's length in its
	 * own semantics, and a {@code CLOB}'s 0.
	 */
	private Spelled spelled(ArgumentNode node, String owner, String packageName, Map<ObjectName, List<Field>> tables,
			boolean[] tablesRead) {
		String dataType = node.dataType();
		if (node.typeName() != null) {
			boolean ref = "REF".equals(dataType);
			ObjectName container = packagesBehindSynonyms.getOrDefault(new ObjectName(node.typeOwner(),
					node.typeName()), new ObjectName(node.typeOwner(), node.typeName()));
			return node.typeSubname() != null
					? new Spelled(node.typeSubname(), container.owner(), container.name(), null, null, null, null, null)
					: new Spelled(node.typeName(), node.typeOwner(), null, ref ? "REF" : null, null, null, null, null);
		}
		if ("PL/SQL RECORD".equals(dataType)) {
			// a table's %ROWTYPE, which the arguments do not name: by the table of its shape the package depends on
			if (!tablesRead[0]) {
				tables.putAll(dependedTables(owner, Set.of(packageName)));
				tablesRead[0] = true;
			}
			ObjectName table = chosen(node.children().stream().map(ArgumentNode::asField).toList(), tables,
					Dictionary::shapeMatch);
			return table == null ? new Spelled(null, null, null, null, null, null, null, null)
					: new Spelled(table.name() + ROWTYPE_SUFFIX, table.owner(), null, null, null, null, null, null);
		}
		return switch (dataType) {
			case "BINARY_INTEGER" -> new Spelled("PLS_INTEGER".equals(node.plsType()) ? "PL/SQL PLS INTEGER"
					: "PL/SQL BINARY INTEGER", null, null, null, null, null, null, null);
			// a timestamp's fraction in DATA_PRECISION, empty for 0, as FieldType reads it
			case "TIMESTAMP", "TIMESTAMP WITH TIME ZONE", "TIMESTAMP WITH LOCAL TIME ZONE" -> new Spelled(
					dataType.replace("TIME ZONE", "TZ"), null, null, null, null,
					node.precision() == null ? Integer.valueOf(0) : node.precision(), null, null);
			case "NUMBER" -> new Spelled(dataType, null, null, null, node.precision(),
					node.precision() != null && node.scale() == null ? Integer.valueOf(0) : node.scale(), null, null);
			case "VARCHAR2", "VARCHAR", "CHAR", "NVARCHAR2", "NCHAR" -> new Spelled(dataType, null, null, null, null,
					null, node.charLength(), node.charUsed());
			case "RAW" -> new Spelled(dataType, null, null, null, null, null, node.dataLength(), null);
			case "CLOB", "NCLOB" -> new Spelled(dataType, null, null, null, null, null, 0, null);
			default -> new Spelled(dataType, null, null, null, node.precision(), node.scale(), null, null);
		};
	}

	/**
	 * An {@code INDEX BY}'s type as a message names it: {@code PLS_INTEGER}, or a text's with the length it declares,
	 * {@code VARCHAR2(10)}, which {@code UPPER_BOUND} gives, the same for {@code VARCHAR2(10)} and
	 * {@code VARCHAR2(10 CHAR)}, measured on 12.2 and 26ai (#227).
	 */
	private static String indexByOf(String indexBy, Integer length) {
		return indexBy != null && indexBy.contains("CHAR") && length != null ? indexBy + "(" + length + ")" : indexBy;
	}

	private static List<List<String>> chunks(Collection<String> names) {
		List<String> distinct = List.copyOf(new LinkedHashSet<>(names));
		List<List<String>> chunks = new ArrayList<>();
		for (int from = 0; from < distinct.size(); from += RoutineSignatures.NAMES_PER_QUERY) {
			chunks.add(distinct.subList(from, Math.min(distinct.size(), from + RoutineSignatures.NAMES_PER_QUERY)));
		}
		return chunks;
	}

	private static String marks(int count) {
		return String.join(", ", java.util.Collections.nCopies(count, "?"));
	}
}
