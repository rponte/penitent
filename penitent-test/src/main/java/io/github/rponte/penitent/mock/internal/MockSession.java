package io.github.rponte.penitent.mock.internal;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.JsonCodec;
import io.github.rponte.penitent.internal.convert.CompositeType;
import io.github.rponte.penitent.internal.metadata.Dictionary;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.proxy.RoutineInvocationHandler;
import io.github.rponte.penitent.internal.proxy.Views;

/**
 * One test's mocks: its edition, the stubs of each package, compiled into the edition as they come, the subtypes its
 * {@code %ROWTYPE} records go by there, and the calls recorded, for {@code verify}. Everything that is DDL runs on a
 * connection of its own, outside any transaction of the test, since DDL commits.
 */
public final class MockSession implements RowTypes {

	/** The version of {@code penitent-mock-schema.sql} this library expects. */
	static final int SCHEMA_VERSION = 2;

	private static final String PREFIX = "PENITENT_MOCK_";

	/**
	 * The editions of the mocks that began in this JVM and have not ended. One found in the database and not here was
	 * left by a run that died, and is dropped; one found here belongs to mocks still on, and is left alone.
	 */
	private static final java.util.Set<String> ACTIVE = java.util.concurrent.ConcurrentHashMap.newKeySet();

	private final EditionDataSource dataSource;
	private final DataSource base;
	/**
	 * The proxy that describes an interface's routines and writes a stub's values, one per interface and settings: the
	 * settings of the application's proxy the mock stands for, so that it binds and converts as that one does (#395).
	 */
	private final Map<Described, Object> describers = new HashMap<>();

	/** An interface, with settings compared by identity: equal settings made twice only describe it twice. */
	private record Described(Class<?> type, PlsqlSettings settings) {
	}
	private final Map<String, String> bodies = new HashMap<>();
	/**
	 * The PL/SQL compiler settings each mocked unit is compiled with in this test's edition, by the unit, as
	 * {@code bodies}: the real unit's, or, for a copy, the real spec's (#744).
	 */
	private final Map<String, Map<String, String>> compilerSettings = new HashMap<>();
	/**
	 * The copies of Oracle's packages compiled in this test's edition (#658), by the package they stand for, as
	 * {@code SYS.DBMS_RANDOM}: each copy's name in the schema of the mocks, the one the code calls it by.
	 */
	private final Map<String, String> copies = new HashMap<>();
	/**
	 * The packages of another application's schema named with their owner whose body is replaced in this test's edition,
	 * under that owner (#742), as {@code LEDGER.RATES_PKG}.
	 */
	private final Set<String> underOwner = new HashSet<>();
	private final Map<String, List<Stub>> stubsByPackage = new LinkedHashMap<>();
	/** How a call no stub matches shows each stub, as the test wrote it (#320). */
	private final Map<Stub, String> shownStubs = new HashMap<>();
	private final Map<String, String> rowTypes = new HashMap<>();
	/**
	 * Below Oracle 18c, the package of builders of each package of types, by the package as PL/SQL names it: see
	 * {@link #buildersOf}.
	 */
	private final Map<String, Builders> builders = new HashMap<>();
	/**
	 * Whether the database has the qualified expressions of a RECORD and an {@code INDEX BY}, from Oracle 18c on: a stub
	 * writes them so; below, by their builders (#344).
	 */
	private boolean qualifiedExpressions;

	/**
	 * Whether a LOB the stub makes reaches the caller in an {@code INDEX BY}, from Oracle 18c on: below, Oracle frees it
	 * as it hands the {@code INDEX BY} back, so such a stub is refused (#678).
	 */
	private boolean readsLobsOfIndexBy = true;

	/** Whether the mocks reset the packages' state as they enter the edition, where it crosses editions (#388). */
	private boolean resetsPackageState;

	/** How the stubs and verify tell two JSON documents apart, on this database's version: see JsonDocuments. */
	private String sameDocument = JsonDocuments.sameDocument(false);

	/**
	 * The function that writes a composite type as JSON, by the type as PL/SQL names it, with an empty function for one
	 * the mocks do not write so far: see {@link #serializerOf}.
	 */
	private final Map<String, Serializer> serializers = new HashMap<>();
	/** The function that removes paths from a composite written as JSON, compiled once a test needs it (#322). */
	private String stripper;
	private final Map<String, List<String>> partsByDriverName = new HashMap<>();
	/** The packages a script replaced in this test, which a stub would undo, as {@code SCHEMA.NAME}. */
	private final java.util.Set<String> scriptedPackages = new java.util.HashSet<>();
	/**
	 * The packages of the routines mocked, whose arguments may name the columns of another package's cursor they take,
	 * before 19c, as the core names them (#382).
	 */
	private final java.util.Set<Dictionary.ObjectName> namers = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private volatile String edition;
	/** The schema of the mocks, whose packages have editions: where the subtypes of {@code %ROWTYPE} records go. */
	private String schema;
	private String defaultEdition;

	public MockSession(EditionDataSource dataSource) {
		this.dataSource = dataSource;
		this.base = dataSource.target();
	}

	// ---------------------------------------------------------------- the edition

	public void begin() {
		if (edition != null) {
			throw new IllegalStateException("the mocks already began, in edition " + edition + ": end them first");
		}
		long start = System.nanoTime();
		try (Connection connection = connection()) {
			// a driver older than the library's minimum, whose verify fails and whose INDEX BY comes back as nulls (#400),
			// or a database older than 12.1, without the views a package's types are read from (#450)
			io.github.rponte.penitent.internal.driver.DriverProfile.requireSupported(connection);
			Prerequisites.require(connection, SCHEMA_VERSION);
			schema = single(connection, "SELECT SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') FROM DUAL");
			// what the database's version takes apart in the mocks' paths, as its dialect says (#562)
			io.github.rponte.penitent.internal.dialect.OracleDialect dialect =
					io.github.rponte.penitent.internal.dialect.Session.of(connection).dialect();
			qualifiedExpressions = dialect.hasQualifiedExpressions();
			readsLobsOfIndexBy = dialect.readsLobsOfIndexBy();
			sameDocument = JsonDocuments.sameDocument(!dialect.readsJsonClobWhole());
			resetsPackageState = !dialect.keepsPackageStateAcrossEditions();
			defaultEdition = single(connection,
					"SELECT PROPERTY_VALUE FROM DATABASE_PROPERTIES WHERE PROPERTY_NAME = 'DEFAULT_EDITION'");
			dropLeftovers(connection);
			String created = PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
			EditionDataSource.execute(connection, "CREATE EDITION " + created + " AS CHILD OF " + defaultEdition);
			ACTIVE.add(created);
			edition = created;
			MockLog.began(created, start);
		} catch (SQLException e) {
			throw new IllegalStateException("failed to create the test's edition: " + e.getMessage(), e);
		}
		dataSource.enter(edition, defaultEdition, this, resetsPackageState);
	}

	public void end() {
		if (edition == null) {
			return;
		}
		String ending = edition;
		dataSource.enter(null, defaultEdition, null, false);
		edition = null;
		stubsByPackage.clear();
		shownStubs.clear();
		bodies.clear();
		compilerSettings.clear();
		copies.clear();
		underOwner.clear();
		scriptedPackages.clear();
		synchronized (rowTypes) {
			rowTypes.clear();
		}
		synchronized (builders) {
			builders.clear();
		}
		synchronized (serializers) {
			serializers.clear();
			stripper = null;
		}
		// ended either way: an edition that cannot be dropped now is a leftover, for the next begin to drop
		ACTIVE.remove(ending);
		long start = System.nanoTime();
		try (Connection connection = connection()) {
			drop(connection, ending);
			MockLog.ended(ending, start);
		} catch (SQLException e) {
			String cause = (TRANSIENT.contains(e.getErrorCode()) ? ", in " + DROP_ATTEMPTS + " attempts" : "")
					+ (e.getErrorCode() == EDITION_GONE || e.getErrorCode() != EDITION_IN_USE
							&& TRANSIENT.contains(e.getErrorCode()) ? ""
									: " (a connection taken in the test may still be open, and in it)");
			throw new IllegalStateException("failed to drop the test's edition " + ending + cause + ": "
					+ e.getMessage().strip() + "; " + editionsAfter(ending), e);
		}
	}

	/**
	 * ORA-38802, "edition does not exist": from a drop that removed the edition itself, on 21c XE now and then, which is
	 * done; or the edition was gone before the drop, dropped by another session, which fails (#480).
	 */
	private static final int EDITION_GONE = 38802;

	/**
	 * What {@code ALL_EDITIONS} held once dropping {@code edition} failed: its row and whether it is usable, or that it
	 * had none, and the other editions of the mocks; for a failure seen once to tell more the next time (#480).
	 */
	private String editionsAfter(String edition) {
		try (Connection connection = connection()) {
			List<String> found = strings(connection, "SELECT EDITION_NAME || ' (USABLE = ' || USABLE || ')'"
					+ " FROM ALL_EDITIONS WHERE EDITION_NAME LIKE 'PENITENT\\_MOCK\\_%' ESCAPE '\\' ORDER BY EDITION_NAME");
			String mine = found.stream().filter(row -> row.startsWith(edition + " ")).findFirst().orElse(null);
			List<String> others = found.stream().filter(row -> !row.startsWith(edition + " ")).toList();
			return "ALL_EDITIONS then had " + (mine == null ? "no row for " + edition : mine) + ", and "
					+ (others.isEmpty() ? "no other edition of the mocks" : "these other editions of the mocks: "
							+ String.join(", ", others));
		} catch (SQLException | RuntimeException e) {
			return "ALL_EDITIONS could not be read then: " + e.getMessage();
		}
	}

	/**
	 * Editions left by a run that died: there can be only one child of the default edition. One of mocks still on in
	 * this JVM is not a leftover: these mocks are refused instead, since only one test mocks a database at a time.
	 */
	private static void dropLeftovers(Connection connection) throws SQLException {
		List<String> found = strings(connection,
				"SELECT EDITION_NAME FROM ALL_EDITIONS WHERE EDITION_NAME LIKE 'PENITENT\\_MOCK\\_%' ESCAPE '\\'");
		for (String edition : found) {
			if (ACTIVE.contains(edition)) {
				throw new IllegalStateException("other mocks began on this database, in edition " + edition + ", and have"
						+ " not ended: tests that mock a database run one at a time, since an edition can have only one"
						+ " child, and two pools of the same database cannot share mocks yet");
			}
		}
		for (String leftover : found) {
			drop(connection, leftover);
			MockLog.leftover(leftover);
		}
	}

	/** ORA-38805, "edition is in use". */
	private static final int EDITION_IN_USE = 38805;

	/**
	 * Errors that dropping an edition gets past when run again: a deadlock, ORA-00060, which Oracle rolls back and
	 * expects to be run again; and ORA-00604 over ORA-04043, an object of the edition gone during the drop's recursive
	 * SQL. Oracle 19c on the Autonomous Database showed both, now and then, in the CI. And ORA-38805, the edition in
	 * use by a session the database killed in the test, with ORA-00603, until its process is gone: Oracle 12.2 showed it
	 * for under half a second (#678). A connection the test left open holds it for good, and fails after the attempts.
	 */
	private static final java.util.Set<Integer> TRANSIENT = java.util.Set.of(60, 604, 4043, EDITION_IN_USE);

	private static final int DROP_ATTEMPTS = 3;

	/**
	 * Drops {@code edition}, its objects and its recorded calls. A transient error is run past, up to
	 * {@value #DROP_ATTEMPTS} attempts, each one logged; any other fails at once.
	 */
	private static void drop(Connection connection, String edition) throws SQLException {
		boolean existed = exists(connection, edition);
		for (int attempt = 1;; attempt++) {
			try {
				EditionDataSource.execute(connection, "DROP EDITION " + edition + " CASCADE");
				break;
			} catch (SQLException e) {
				if (e.getErrorCode() == EDITION_GONE && existed && !exists(connection, edition)) {
					// the drop's own: 21c XE answers ORA-38802 now and then to a drop that removed the edition, with
					// no other session dropping it, as the database's log of the editions' DDL showed (#480)
					MockLog.droppedDespite(edition, e);
					break;
				}
				if (attempt == DROP_ATTEMPTS || !TRANSIENT.contains(e.getErrorCode())) {
					throw e;
				}
				MockLog.retriedDrop(edition, attempt, DROP_ATTEMPTS, e);
				pause(attempt);
			}
		}
		try (PreparedStatement delete = connection.prepareStatement(
				"DELETE FROM PENITENT_MOCK_CALLS WHERE EDITION_NAME = ?")) {
			delete.setString(1, edition);
			delete.executeUpdate();
		}
		if (!connection.getAutoCommit()) {
			connection.commit();
		}
	}

	/** Whether {@code ALL_EDITIONS} has {@code edition}. */
	private static boolean exists(Connection connection, String edition) throws SQLException {
		try (PreparedStatement query = connection.prepareStatement(
				"SELECT COUNT(*) FROM ALL_EDITIONS WHERE EDITION_NAME = ?")) {
			query.setString(1, edition);
			try (java.sql.ResultSet result = query.executeQuery()) {
				result.next();
				return result.getInt(1) > 0;
			}
		}
	}

	/** A short wait before trying again, longer each time, so that what held the edition can finish. */
	private static void pause(int attempt) {
		try {
			Thread.sleep(500L * attempt);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	// ---------------------------------------------------------------- stubbing

	@SuppressWarnings("unchecked")
	public <T> T mock(Class<T> type, PlsqlSettings settings) {
		requireBegun();
		MockHandler handler = new MockHandler(this, type, settings);
		describerOf(handler);
		return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, handler);
	}

	/**
	 * Adds {@code stub}, or replaces {@code replaced} with it, and compiles its package again. Gives back the stub as it
	 * is kept, with its object types and collections written as PL/SQL: that is the one to replace next time.
	 */
	public Stub stub(Stub stub, Stub replaced) {
		requireBegun();
		long start = System.nanoTime();
		RoutineMetadata routine = routineOf(stub.invocation());
		requireOwnPackage(routine);
		stub = new Stub(resolved(routine, stub.invocation(), false), stub.action());
		Map<String, String> serializers = serializers(routine);
		requireMatchable(routine, byParameter(routine, stub.invocation()), serializers);
		requireNoCursorWritten(routine, stub);
		requireNotScripted(routine);
		stub = written(stub, routine, serializers);
		shownStubs.put(stub, shown(stub, routine, serializers));
		String pkg = packageOf(routine);
		List<Stub> stubs = stubsByPackage.computeIfAbsent(pkg, k -> new ArrayList<>());
		int index = replaced == null ? -1 : stubs.indexOf(replaced);
		if (index >= 0) {
			stubs.set(index, stub);
		} else {
			stubs.add(stub);
		}
		String generated;
		try {
			generated = compile(pkg, routine);
		} catch (RuntimeException e) {
			// refused: the stubs as they were, the one it replaced back, and the body compiled from them again, so
			// that the package answers as before rather than failing with ORA-04063 until the next stub (#330)
			if (index >= 0) {
				stubs.set(index, replaced);
			} else {
				stubs.remove(stub);
			}
			shownStubs.remove(stub);
			try {
				compile(pkg, routine);
			} catch (RuntimeException restoring) {
				e.addSuppressed(restoring);
			}
			// recompiled all the same, twice: a session that used the package meets ORA-04068 (#57)
			dataSource.recompiled(pkg, "the stub of " + routine.qualifiedName() + " that was refused, the body compiled"
					+ " back as it was");
			throw e;
		}
		dataSource.recompiled(pkg, "the stub of " + routine.qualifiedName());
		MockLog.stubbed(MockLog.call(routine.qualifiedName(), stub.invocation().matchers()), stub.action(), start);
		MockLog.generated(generated);
		return stub;
	}

	/**
	 * {@code stub}, with the value it returns, those it sets as OUT values and those its arguments are matched with
	 * written as PL/SQL. The core encodes each value as a call would send it, through the method's or the parameter's
	 * converter and {@code @PlsqlBoolean}, so the mapping is the one the application uses: an enum by its name, a UUID
	 * as text, a boolean by its literals, {@code @PlsqlType} and {@code @PlsqlAttr} for a composite; and the PL/SQL is
	 * written from what it encoded. A RECORD, a {@code %ROWTYPE} and an {@code INDEX BY} have no constructor, and are
	 * written as qualified expressions, as {@link PlsqlLiterals#constructor} says; below Oracle 18c, which has none, by
	 * their builders (see {@link #buildersOf}).
	 */
	private Stub written(Stub stub, RoutineMetadata routine, Map<String, String> serializers) {
		Invocation invocation = stub.invocation();
		Stub.Action action = stub.action();
		boolean returns = action instanceof Stub.Return returned && returned.function() && returned.value() != null;
		List<Matcher> matchers = new ArrayList<>(invocation.matchers());
		List<Integer> outs = new ArrayList<>();
		List<Integer> equals = new ArrayList<>();
		List<Integer> inOuts = new ArrayList<>();
		List<Integer> ignorings = new ArrayList<>();
		for (int i = 0; i < matchers.size(); i++) {
			if (matchers.get(i) instanceof Matcher.Out out && out.value() != null) {
				outs.add(i);
			} else if (matchers.get(i) instanceof Matcher.EqualIgnoring) {
				ignorings.add(i);
			} else if (matchers.get(i) instanceof Matcher.Equal equal && equal.value() != null) {
				equals.add(i);
			} else if (matchers.get(i) instanceof Matcher.InOut inOut
					&& (inOut.cameIn() != null || inOut.goesOut() != null)) {
				inOuts.add(i);
			}
		}
		if (action instanceof Stub.Return returned && returned.function() && returned.value() == null
				&& routine.returnValue().filter(RoutineMetadata.Argument::isStruct).isPresent()) {
			// a RECORD returned null, which PL/SQL holds as one of NULL fields: refused if one of them is NOT NULL, as
			// a call's (#436)
			try (Connection connection = connection()) {
				Views.handlerOf(describerOf(invocation.mock())).encodeReturn(invocation.method(), null, connection);
			} catch (SQLException e) {
				throw new IllegalStateException("failed to check the return value of " + routine.qualifiedName() + ": "
						+ e.getMessage(), e);
			}
		}
		if (!returns && outs.isEmpty() && equals.isEmpty() && inOuts.isEmpty() && ignorings.isEmpty()) {
			return stub;
		}
		RoutineInvocationHandler handler = Views.handlerOf(describerOf(invocation.mock()));
		Method method = invocation.method();
		try (Connection connection = connection()) {
			if (returns) {
				RoutineMetadata.Argument returned = routine.returnValue().orElseThrow();
				action = new Stub.Return(literal(lobsHandedBack(handler.encodeReturn(method,
						((Stub.Return) action).value(), connection), returned, "the return value of " + routine
								.qualifiedName()), returned, connection), true);
			}
			for (int i : outs) {
				RoutineMetadata.Argument out = routine.parameters().get(i);
				matchers.set(i, new Matcher.Out(literal(lobsHandedBack(handler.encodeParameter(method, i,
						((Matcher.Out) matchers.get(i)).value(), connection), out, out.name() + " of "
								+ routine.qualifiedName()), out, connection)));
			}
			Parameter[] javaParameters = method.getParameters();
			for (int i : equals) {
				Object value = ((Matcher.Equal) matchers.get(i)).value();
				PlsqlLiterals.Written literal = literal(handler.encodeParameter(method, i, value, connection),
						routine.parameters().get(i), connection);
				// a composite compared by value leaves out what its classes ignore (#322)
				String leftOut = serializers.containsKey(argumentOf(routine, method, javaParameters, i).name())
						? leftOut(routine, handler, method, i, List.of(), value, connection) : null;
				matchers.set(i, leftOut == null ? new Matcher.Equal(matched(handler.sendsJsonDocument(method, i), literal,
						routine.parameters().get(i)))
						: new Matcher.EqualIgnoring(literal, List.of(), leftOut));
			}
			for (int i : ignorings) {
				Matcher.EqualIgnoring ignoring = (Matcher.EqualIgnoring) matchers.get(i);
				matchers.set(i, new Matcher.EqualIgnoring(literal(handler.encodeParameter(method, i, ignoring.value(),
						connection), routine.parameters().get(i), connection), ignoring.fields(), leftOut(routine, handler,
								method, i, ignoring.fields(), ignoring.value(), connection)));
			}
			for (int i : inOuts) {
				Matcher.InOut inOut = (Matcher.InOut) matchers.get(i);
				matchers.set(i, new Matcher.InOut(
						inOut.cameIn() == null ? null
								: matched(handler.sendsJsonDocument(method, i), literal(handler.encodeParameter(method,
										i, inOut.cameIn(), connection), routine.parameters().get(i), connection),
										routine.parameters().get(i)),
						inOut.goesOut() == null ? null
								: literal(lobsHandedBack(handler.encodeParameter(method, i, inOut.goesOut(), connection),
										routine.parameters().get(i), routine.parameters().get(i).name() + " of "
												+ routine.qualifiedName()), routine.parameters().get(i), connection)));
			}
		} catch (SQLException e) {
			throw new IllegalStateException("failed to write the stub of " + routine.qualifiedName() + " as PL/SQL: "
					+ e.getMessage(), e);
		}
		return new Stub(new Invocation(invocation.mock(), method, List.copyOf(matchers)), action);
	}

	/**
	 * {@code encoded}, a value the stub hands back in {@code argument}, as it is; refused below Oracle 18c if it is an
	 * {@code INDEX BY} holding a LOB, which the stub makes in the call and Oracle frees as it hands the {@code INDEX BY}
	 * back: the call could never read it, and now and then the database kills the session as it frees it, with
	 * ORA-00600 [kghufree_06] (#678). A null LOB is none, and goes.
	 */
	private Object lobsHandedBack(Object encoded, RoutineMetadata.Argument argument, String where) throws SQLException {
		if (!readsLobsOfIndexBy && argument.isIndexBy() && holdsLob(encoded)) {
			throw new PlsqlMappingException(where + ": Oracle before 18c frees a LOB an INDEX BY holds, a CLOB, an"
					+ " NCLOB, a BLOB or an OBJECT's attribute, as it hands the INDEX BY back, and a stub makes each LOB it"
					+ " returns: the call would fail reading it, and now and then the database kills the session freeing"
					+ " it. Stub the LOBs as null, or run this test on Oracle 18c or later");
		}
		return encoded;
	}

	/** Whether {@code value}, as the core encoded it, holds a LOB that is not null, at any depth. */
	private static boolean holdsLob(Object value) throws SQLException {
		if (value instanceof java.sql.Clob || value instanceof java.sql.Blob) {
			return true;
		}
		if (value instanceof io.github.rponte.penitent.internal.driver.IndexByText.Sent sent) {
			return holdsLob(sent.values());
		}
		if (value instanceof java.sql.Struct struct) {
			for (Object attribute : struct.getAttributes()) {
				if (holdsLob(attribute)) {
					return true;
				}
			}
		} else if (value instanceof java.sql.Array array && array.getArray() instanceof Object[] elements) {
			for (Object element : elements) {
				if (holdsLob(element)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * What a stub matches an argument with: {@code literal}, the value as PL/SQL, marked as a document when the Java
	 * parameter sends a JSON document, a {@code PlsqlJson} or a value whose converter's database type is one, and the
	 * Oracle parameter is text, a {@code VARCHAR2} or a {@code CLOB}, so that it matches by document, as
	 * {@code PlsqlJson.equals} compares (#325). Oracle's {@code JSON} matches by document whatever the Java type.
	 */
	private static Object matched(boolean document, PlsqlLiterals.Written literal, RoutineMetadata.Argument parameter) {
		return document && !parameter.isJson() ? new PlsqlLiterals.Document(literal.sql()) : literal;
	}

	/** A stub's shown value is cut beyond this many characters, so that a message shows the others too. */
	private static final int STUB_VALUE_SHOWN = 200;

	/**
	 * How a call no stub matches shows {@code stub}, written (see {@link #written}): its IN arguments in the routine's
	 * order, as the arguments are shown, {@code any()} and {@code isNull()} by name, a value in the form an argument
	 * is shown in, as the database writes it into JSON, and {@code eqIgnoringFields} with its value and the fields it
	 * names, its value without what it leaves out (#320).
	 */
	private String shown(Stub stub, RoutineMetadata routine, Map<String, String> serializers) {
		Map<String, Matcher> byParameter = byParameter(routine, stub.invocation());
		StringJoiner shown = new StringJoiner(",", "[", "]");
		try (Connection connection = connection()) {
			for (RoutineMetadata.Argument parameter : routine.parameters()) {
				if (!parameter.isIn()) {
					continue;
				}
				Matcher matcher = byParameter.get(parameter.name());
				Object value = matcher instanceof Matcher.Equal equal ? equal.value()
						: matcher instanceof Matcher.EqualIgnoring ignoring ? ignoring.value()
						: matcher instanceof Matcher.InOut inOut ? inOut.cameIn() : null;
				boolean any = matcher == null || matcher instanceof Matcher.Any || matcher instanceof Matcher.Out;
				if (any || value == null) {
					shown.add(any ? "any()" : "isNull()");
					continue;
				}
				String leftOut = matcher instanceof Matcher.EqualIgnoring ignoring ? ignoring.leftOut() : null;
				String json = cut(shownValue(parameter, value, serializers.get(parameter.name()), leftOut, connection));
				if (matcher instanceof Matcher.EqualIgnoring ignoring && !ignoring.fields().isEmpty()) {
					StringBuilder ignoringFields = new StringBuilder("eqIgnoringFields(").append(json);
					ignoring.fields().forEach(field -> ignoringFields.append(", \"").append(field).append('"'));
					json = ignoringFields.append(')').toString();
				}
				shown.add(json);
			}
		} catch (SQLException | RuntimeException e) {
			// a message is not worth failing a stub the routine took: the stub is shown as written
			return cut(String.valueOf(stub.invocation().matchers()));
		}
		return shown.toString();
	}

	/**
	 * A stub's value, written, as the database writes it into JSON, as an argument is shown: a composite by its
	 * writer, without what {@code leftOut} names; a {@code BOOLEAN} as {@code true} or {@code false}; anything else as
	 * the mocked body writes it (see {@link JsonText}), so a date, a number or a text is written as the argument's is;
	 * Oracle's {@code JSON} type, from 21c on, through {@code JSON_ARRAY}.
	 */
	private String shownValue(RoutineMetadata.Argument parameter, Object value, String serializer, String leftOut,
			Connection connection) throws SQLException {
		if (serializer != null) {
			return serialized(connection, serializer, (PlsqlLiterals.Written) value, leftOut);
		}
		if (parameter.isBoolean()) {
			return PlsqlLiterals.of(value).equalsIgnoreCase("TRUE") ? "true" : "false";
		}
		// into a variable of the parameter's type first: the literal, of 32 KB pieces as the stub's, is PL/SQL's, and
		// SQL takes 4,000 bytes
		JsonText.Writer writer = new JsonText.Writer();
		String type = variableType(parameter);
		String scalar = writer.scalar(type, "l_value");
		String declare = "DECLARE\n  l_value " + type + " := " + BodyRewriter.written(parameter, value) + ";\n";
		try (java.sql.CallableStatement call = connection.prepareCall(scalar != null
				? declare + writer.declarations() + "BEGIN\n  ? := " + scalar + ";\nEND;"
				: declare + "BEGIN\n  SELECT JSON_ARRAY(l_value NULL ON NULL RETURNING CLOB) INTO ? FROM DUAL;\nEND;")) {
			call.registerOutParameter(1, java.sql.Types.CLOB);
			call.execute();
			String text = call.getString(1);
			return scalar != null ? text : text.substring(1, text.length() - 1);
		}
	}

	/**
	 * A PL/SQL variable's type for a value of a scalar {@code parameter}: text as a {@code CLOB}, which no stub's value
	 * overflows, and which {@code JSON_ARRAY} writes as it writes a {@code VARCHAR2}; national text taken into the
	 * database's character set, as the message shows it; bytes at their PL/SQL maximum.
	 */
	private static String variableType(RoutineMetadata.Argument parameter) {
		return switch (parameter.dataType()) {
			case "VARCHAR2", "CHAR", "VARCHAR", "LONG", "NVARCHAR2", "NCHAR", "NCLOB" -> "CLOB";
			case "RAW", "LONG RAW" -> "RAW(32767)";
			case "FLOAT", "PLS_INTEGER", "BINARY_INTEGER" -> "NUMBER";
			default -> parameter.dataType();
		};
	}

	private static String cut(String value) {
		return value.length() <= STUB_VALUE_SHOWN ? value
				: value.substring(0, STUB_VALUE_SHOWN) + "... (" + value.length() + " characters)";
	}

	/** A value the core encoded, written as PL/SQL. */
	private PlsqlLiterals.Written literal(Object encoded, RoutineMetadata.Argument argument, Connection connection)
			throws SQLException {
		if (encoded instanceof String text && BodyRewriter.national(argument)) {
			return new PlsqlLiterals.Written(PlsqlLiterals.nationalText(text, BodyRewriter.lob(argument)));
		}
		return PlsqlLiterals.constructor(encoded, driverName -> markOf(driverName, connection), connection);
	}

	/**
	 * How PL/SQL writes a value of the type the driver names {@code driverName}, from the dictionary: a type of a
	 * package, a RECORD or a collection, by its name, with named indexes if it is an {@code INDEX BY}; an object type or
	 * a collection of the schema, by its name; and a table, which the driver names for its {@code %ROWTYPE}, by the
	 * RECORD of its columns that {@link #rowPackage} declares, since a {@code %ROWTYPE} has no qualified expression and
	 * Oracle assigns that RECORD to it. A table and a type of one schema cannot share a name, so this is not ambiguous.
	 * Below 18c, which has no qualified expressions, a RECORD, the {@code %ROWTYPE}'s one included, and an
	 * {@code INDEX BY} by their builders (see {@link #buildersOf}); the rest as from 18c on.
	 */
	private PlsqlLiterals.Mark markOf(String driverName, Connection connection) throws SQLException {
		CompositeType cursor = cursorRowOf(driverName, connection);
		if (cursor != null) {
			// a cursor's %ROWTYPE has no qualified expression either: the RECORD of its columns stands for it (#350)
			String rowPackage = rowPackage(cursor.qualifiedBindName(), cursor);
			return qualifiedExpressions
					? new PlsqlLiterals.Mark("\"" + schema + "\"." + rowPackage + ".LITERAL_T", false)
					: built(connection, schema, rowPackage, "LITERAL_T");
		}
		List<String> parts = partsByDriverName.get(driverName);
		if (parts == null) {
			parts = partsOf(driverName, connection);
			partsByDriverName.put(driverName, parts);
		}
		if (parts.size() == 3) {
			try (PreparedStatement select = connection.prepareStatement("SELECT INDEX_BY, ELEM_TYPE_NAME FROM"
					+ " ALL_PLSQL_COLL_TYPES WHERE OWNER = ? AND PACKAGE_NAME = ? AND TYPE_NAME = ?")) {
				for (int i = 0; i < 3; i++) {
					select.setString(i + 1, parts.get(i));
				}
				try (ResultSet rows = select.executeQuery()) {
					boolean collection = rows.next();
					boolean indexed = collection && rows.getString(1) != null;
					if (qualifiedExpressions || collection && !indexed) {
						// a RECORD's fields by their types, a collection's element by its own, which a BOOLEAN's value
						// needs (#557, #558)
						return new PlsqlLiterals.Mark(PlsqlLiterals.quoted(parts), indexed, collection
								? java.util.Collections.singletonList(rows.getString(2)) : fieldTypes(connection, parts));
					}
					// below 18c, a RECORD and an INDEX BY have no qualified expression: their builders stand for it
					return built(connection, parts.get(0), parts.get(1), parts.get(2), collection ? rows.getString(2) : null);
				}
			}
		}
		if (parts.size() == 2) {
			try (PreparedStatement select = connection.prepareStatement("SELECT 1 FROM ALL_TYPES WHERE OWNER = ? AND"
					+ " TYPE_NAME = ?")) {
				select.setString(1, parts.get(0));
				select.setString(2, parts.get(1));
				try (ResultSet rows = select.executeQuery()) {
					if (!rows.next()) {
						CompositeType table = new CompositeType(CompositeType.Kind.ROWTYPE, parts.get(0), null,
								parts.get(1), parts.get(1) + "%ROWTYPE");
						String rowPackage = rowPackage(table.qualifiedBindName(), table);
						return qualifiedExpressions
								? new PlsqlLiterals.Mark("\"" + schema + "\"." + rowPackage + ".LITERAL_T", false)
								: built(connection, schema, rowPackage, "LITERAL_T");
					}
				}
			}
			return new PlsqlLiterals.Mark(PlsqlLiterals.quoted(parts), false, attributeTypes(connection, parts));
		}
		return new PlsqlLiterals.Mark(PlsqlLiterals.quoted(parts), false);
	}

	/**
	 * The cursor's {@code %ROWTYPE} the driver names {@code driverName}, as {@code SCHEMA.PACKAGE.CURSOR%ROWTYPE} or, on
	 * driver 23, {@code "SCHEMA"."PACKAGE.CURSOR%ROWTYPE"}: a type of the package that {@code ALL_PLSQL_TYPES} lists of
	 * typecode {@code CURSOR ROWTYPE}; {@code null} for any other name (#350).
	 */
	private static CompositeType cursorRowOf(String driverName, Connection connection) throws SQLException {
		String name = driverName.replace("\"", "");
		if (!name.toUpperCase(Locale.ROOT).endsWith("%ROWTYPE")) {
			return null;
		}
		String[] parts = name.split("\\.");
		if (parts.length != 3) {
			return null;
		}
		try (PreparedStatement select = connection.prepareStatement("SELECT 1 FROM ALL_PLSQL_TYPES WHERE OWNER = ? AND"
				+ " PACKAGE_NAME = ? AND TYPE_NAME = ? AND TYPECODE = 'CURSOR ROWTYPE'")) {
			for (int i = 0; i < 3; i++) {
				select.setString(i + 1, parts[i]);
			}
			try (ResultSet rows = select.executeQuery()) {
				return rows.next() ? CompositeType.cursorRowtype(parts[0], parts[1], parts[2]) : null;
			}
		}
	}

	/** The types of an object type's attributes, in their order, as the dictionary declares them; none for a collection. */
	/**
	 * The types of a package RECORD's fields, {@code parts} its owner, package and name, in their order: what
	 * {@code ALL_TYPE_ATTRS} gives of an OBJECT's attributes, which a RECORD is not in (#557). A {@code BOOLEAN} field's
	 * value, which the core binds as a number, is then written as {@code TRUE} or {@code FALSE}.
	 */
	private static List<String> fieldTypes(Connection connection, List<String> parts) throws SQLException {
		List<String> types = new ArrayList<>();
		try (PreparedStatement select = connection.prepareStatement("SELECT ATTR_TYPE_NAME FROM ALL_PLSQL_TYPE_ATTRS"
				+ " WHERE OWNER = ? AND PACKAGE_NAME = ? AND TYPE_NAME = ? ORDER BY ATTR_NO")) {
			for (int i = 0; i < 3; i++) {
				select.setString(i + 1, parts.get(i));
			}
			try (ResultSet rows = select.executeQuery()) {
				while (rows.next()) {
					types.add(rows.getString(1));
				}
			}
		}
		return types;
	}

	private static List<String> attributeTypes(Connection connection, List<String> parts) throws SQLException {
		List<String> types = new ArrayList<>();
		try (PreparedStatement select = connection.prepareStatement("SELECT ATTR_TYPE_NAME FROM ALL_TYPE_ATTRS"
				+ " WHERE OWNER = ? AND TYPE_NAME = ? ORDER BY ATTR_NO")) {
			select.setString(1, parts.get(0));
			select.setString(2, parts.get(1));
			try (ResultSet rows = select.executeQuery()) {
				while (rows.next()) {
					types.add(rows.getString(1));
				}
			}
		}
		return types;
	}

	/**
	 * The parts of a name the driver gives, as the dictionary has them: the reading of {@link PlsqlLiterals#readings}
	 * that names a type, a table or a view, or a type of a package. A name no reading finds is split on its dots, as
	 * before; one that two readings find, such as an object type {@code "Twin.Box_T"} next to a package {@code "Twin"}
	 * declaring {@code "Box_T"}, is refused, since the driver gives both the same name.
	 */
	private static List<String> partsOf(String driverName, Connection connection) throws SQLException {
		List<List<String>> readings = PlsqlLiterals.readings(driverName);
		if (readings.size() <= 1) {
			return PlsqlLiterals.parts(driverName);
		}
		List<List<String>> found = new ArrayList<>();
		for (List<String> reading : readings) {
			if (exists(reading, connection)) {
				found.add(reading);
			}
		}
		if (found.isEmpty()) {
			return PlsqlLiterals.parts(driverName);
		}
		if (found.size() > 1) {
			StringJoiner names = new StringJoiner(" and ");
			found.forEach(reading -> names.add(PlsqlLiterals.quoted(reading)));
			throw new IllegalStateException("the driver names both " + names + " " + driverName
					+ ", so the mocks cannot tell which type a value is: rename one of them");
		}
		return found.get(0);
	}

	private static boolean exists(List<String> reading, Connection connection) throws SQLException {
		String sql = reading.size() == 3
				? "SELECT 1 FROM ALL_PLSQL_TYPES WHERE OWNER = ? AND PACKAGE_NAME = ? AND TYPE_NAME = ?"
				: "SELECT 1 FROM ALL_TYPES WHERE OWNER = ? AND TYPE_NAME = ? UNION ALL SELECT 1 FROM ALL_OBJECTS"
						+ " WHERE OWNER = ? AND OBJECT_NAME = ? AND OBJECT_TYPE IN ('TABLE', 'VIEW')";
		try (PreparedStatement select = connection.prepareStatement(sql)) {
			for (int i = 0; i < reading.size(); i++) {
				select.setString(i + 1, reading.get(i));
			}
			if (reading.size() == 2) {
				select.setString(3, reading.get(0));
				select.setString(4, reading.get(1));
			}
			try (ResultSet rows = select.executeQuery()) {
				return rows.next();
			}
		}
	}

	/** Compiles the package's body with its stubs, and gives the PL/SQL generated for {@code any}'s routine. */
	private String compile(String pkg, RoutineMetadata any) {
		String body = bodies.computeIfAbsent(pkg, k -> source(any));
		Map<String, BodyRewriter.Subprogram> subprograms = new LinkedHashMap<>();
		for (Stub stub : stubsByPackage.get(pkg)) {
			RoutineMetadata routine = routineOf(stub.invocation());
			subprograms.computeIfAbsent(BodyRewriter.callKey(routine),
					k -> new BodyRewriter.Subprogram(routine, new ArrayList<>(), serializers(routine), stripper,
							sameDocument))
					.stubs().add(new BodyRewriter.StubbedCall(byParameter(routine, stub.invocation()), stub.action(),
							shownStubs.get(stub)));
		}
		Map<String, String> generated = new LinkedHashMap<>();
		boolean owners = underOwner.contains(pkg);
		String mocked = BodyRewriter.rewrite(pkg, body, List.copyOf(subprograms.values()), generated,
				owners ? "\"" + schema + "\"." + BodyRewriter.RECORDER : BodyRewriter.RECORDER);
		List<String> errors;
		try (Connection connection = connection()) {
			requireEditioned(any, connection);
			Map<String, String> settings = compilerSettings.get(pkg);
			if (settings == null) {
				settings = realCompilerSettings(connection, any.schema(), unitName(any), unitType(any));
				compilerSettings.put(pkg, settings);
			}
			String copy = copies.get(pkg);
			if (copy != null) {
				errors = compileInEdition(connection, mocked, schema, copy, "PACKAGE BODY", settings);
			} else if (owners) {
				// the body, as ALL_SOURCE has it, names its package without its owner: created where the session's
				// current schema is, which CREATE ANY PROCEDURE allows (#742)
				try {
					EditionDataSource.execute(connection, "ALTER SESSION SET CURRENT_SCHEMA = \"" + any.schema() + "\"");
					errors = compileInEdition(connection, mocked, any.schema(), unitName(any), unitType(any), settings);
				} finally {
					EditionDataSource.execute(connection, "ALTER SESSION SET CURRENT_SCHEMA = \"" + schema + "\"");
				}
			} else {
				errors = compileInEdition(connection, mocked, any.schema(), unitName(any), unitType(any), settings);
			}
		} catch (SQLException e) {
			throw new IllegalStateException("failed to compile the mocked body of " + pkg + ": " + e.getMessage(), e);
		}
		String tooLarge = tooLarge(pkg, errors);
		if (tooLarge != null) {
			throw new IllegalStateException(tooLarge);
		}
		if (!errors.isEmpty()) {
			throw new IllegalStateException(undeclaredRaise(pkg, errors) + nullInNotNullField(errors)
					+ "the mocked body of " + pkg + " does not compile:\n  " + String.join("\n  ", errors) + "\n"
					+ mocked);
		}
		return generated.get(BodyRewriter.callKey(any));
	}

	/**
	 * What to do when the stubs of {@code pkg} are too large for Oracle to compile, or {@code null} when {@code errors}
	 * are not about size (#130). Oracle writes a stub's value into the body, so a large one, as a collection of 20,000
	 * object types, goes beyond the instance's PGA_AGGREGATE_LIMIT while compiling it, which {@code ALL_ERRORS} gives as
	 * {@code ORA-04036}, on 23ai (#69) as on 26ai. The body is left out of the message: it holds the values written out,
	 * megabytes of them.
	 */
	static String tooLarge(String pkg, List<String> errors) {
		for (String error : errors) {
			int code = error.indexOf("ORA-04036");
			if (code >= 0) {
				return "the stubs of " + pkg + ", with the one just made, are too large for Oracle to compile: compiling"
						+ " the mocked body went beyond the memory the instance allows, " + error.substring(code).strip()
						+ " Stub a smaller value, as a collection of fewer elements, or replace the routine with a script,"
						+ " @PlsqlMockScript, whose PL/SQL builds the value. The body is not shown: it holds the values"
						+ " written out";
			}
		}
		return null;
	}

	/**
	 * Why a stub's record does not compile with {@code PLS-00567}, "cannot pass NULL to a NOT NULL constrained formal
	 * parameter": a {@code NULL} in a {@code NOT NULL} field, which only {@code CHECK_NOT_NULL_RECORD_FIELDS} off lets
	 * through (#483). PL/SQL writes no such record in an expression, as a mock writes a stub's, and holds one only as
	 * a NULL record some of whose fields are assigned. Empty for any other error.
	 */
	private static String nullInNotNullField(List<String> errors) {
		if (errors.stream().noneMatch(error -> error.contains("PLS-00567"))) {
			return "";
		}
		return "a stub gives NULL to a NOT NULL field of a RECORD, which PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS off"
				+ " lets through, but PL/SQL writes no such record in an expression, as a mock writes the stub's, and"
				+ " refuses it with PLS-00567. Give the field a value, or stub the whole record as null, which the"
				+ " routine gets as PL/SQL's NULL record, its NOT NULL fields NULL too. ";
	}

	/**
	 * The likely mistake, when the errors name an exception a stub raises: the dictionary does not list declared
	 * exceptions, so a wrong name shows up only here, as {@code PLS-00302} for an exception the package does not
	 * declare, or {@code PLS-00201} for a package that does not exist.
	 */
	private String undeclaredRaise(String pkg, List<String> errors) {
		for (Stub stub : stubsByPackage.get(pkg)) {
			if (stub.action() instanceof Stub.Raise raise && raise.name().contains(".")
					&& errors.stream().map(error -> error.toUpperCase(Locale.ROOT)).anyMatch(error ->
							error.contains(raise.name()) || error.contains("'"
									+ raise.name().substring(raise.name().lastIndexOf('.') + 1) + "'"))) {
				return raise.name() + ", which a stub raises, is not declared: check that the package declares it in"
						+ " its spec, by this name. ";
			}
		}
		return "";
	}

	/** Runs {@code ddl} in the test's edition, and gives the compilation errors of the object it creates. */
	private List<String> compileInEdition(Connection connection, String ddl, String owner, String name, String type)
			throws SQLException {
		return compileInEdition(connection, ddl, owner, name, type, null);
	}

	/**
	 * Runs {@code ddl} in the test's edition, with the PL/SQL compiler settings {@code settings}, those of the real unit
	 * it stands for, when not {@code null}, and gives the compilation errors of the object it creates (#744). A
	 * {@code CREATE OR REPLACE} takes its settings from the session, which cannot read them back: {@code V$PARAMETER}
	 * and {@code DBMS_UTILITY.GET_PARAMETER_VALUE} are a DBA's. So the unit is compiled first, which stores the
	 * session's settings with it, in the edition; where one differs from {@code settings}, the session takes the real
	 * ones, the unit is compiled again, and the session takes back those the first compilation stored. Compiling it with
	 * {@code ALTER ... COMPILE} and the real settings instead would need {@code ALTER ANY PROCEDURE} for another
	 * schema's. A warning, which the real unit's {@code PLSQL_WARNINGS} may enable, is not an error, nor is an error of
	 * a unit left valid, as {@code PLS-00924}, of {@code PLSQL_CODE_TYPE = NATIVE} where the platform has no native
	 * compilation.
	 */
	private List<String> compileInEdition(Connection connection, String ddl, String owner, String name, String type,
			Map<String, String> settings) throws SQLException {
		try {
			EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + edition);
			EditionDataSource.execute(connection, ddl);
			if (settings != null) {
				Map<String, String> session = compilerSettings(connection, owner, name, type);
				Map<String, String> differing = new LinkedHashMap<>();
				settings.forEach((parameter, value) -> {
					if (session.containsKey(parameter) && !value.equals(session.get(parameter))) {
						differing.put(parameter, value);
					}
				});
				if (!differing.isEmpty()) {
					try {
						for (Map.Entry<String, String> setting : differing.entrySet()) {
							EditionDataSource.execute(connection, alterSession(setting.getKey(), setting.getValue()));
						}
						EditionDataSource.execute(connection, ddl);
					} finally {
						for (String parameter : differing.keySet()) {
							EditionDataSource.execute(connection, alterSession(parameter, session.get(parameter)));
						}
					}
				}
			}
			// an error of a unit left valid is none: PLS-00924, where the platform compiles no native code, which the
			// real unit shows too, compiled as interpreted code
			return strings(connection, "SELECT LINE || ': ' || TEXT FROM ALL_ERRORS e WHERE OWNER = '" + owner
					+ "' AND NAME = '" + name + "' AND TYPE = '" + type + "' AND ATTRIBUTE = 'ERROR' AND NOT EXISTS"
					+ " (SELECT 1 FROM ALL_OBJECTS o WHERE o.OWNER = e.OWNER AND o.OBJECT_NAME = e.NAME AND"
					+ " o.OBJECT_TYPE = e.TYPE AND o.STATUS = 'VALID') ORDER BY SEQUENCE");
		} finally {
			EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + defaultEdition);
		}
	}

	/**
	 * The PL/SQL compiler settings that {@code ALTER SESSION} sets, of the columns of {@code ALL_PLSQL_OBJECT_SETTINGS}
	 * (#744). {@code PLSQL_DEBUG}, deprecated, is not among them below 23ai, and does not change what the code does;
	 * {@code PLSQL_IMPLICIT_CONVERSION_BOOL} is there from 23ai.
	 */
	private static final List<String> COMPILER_SETTINGS = List.of("PLSQL_OPTIMIZE_LEVEL", "PLSQL_CODE_TYPE",
			"PLSQL_WARNINGS", "NLS_LENGTH_SEMANTICS", "PLSQL_CCFLAGS", "PLSCOPE_SETTINGS",
			"PLSQL_IMPLICIT_CONVERSION_BOOL");

	/**
	 * The compiler settings of the unit {@code owner.name} of type {@code type}, as the session's edition has it, by
	 * parameter, or an empty map when the schema of the mocks cannot see them. A setting with no value, as
	 * {@code PLSQL_CCFLAGS} without flags, is empty.
	 */
	private static Map<String, String> compilerSettings(Connection connection, String owner, String name, String type)
			throws SQLException {
		Map<String, String> settings = new LinkedHashMap<>();
		try (PreparedStatement select = connection.prepareStatement("SELECT * FROM ALL_PLSQL_OBJECT_SETTINGS WHERE"
				+ " OWNER = ? AND NAME = ? AND TYPE = ?")) {
			select.setString(1, owner);
			select.setString(2, name);
			select.setString(3, type);
			try (ResultSet rows = select.executeQuery()) {
				if (rows.next()) {
					java.sql.ResultSetMetaData columns = rows.getMetaData();
					for (int i = 1; i <= columns.getColumnCount(); i++) {
						String column = columns.getColumnName(i).toUpperCase(Locale.ROOT);
						if (COMPILER_SETTINGS.contains(column)) {
							String value = rows.getString(i);
							settings.put(column, value == null ? "" : value);
						}
					}
				}
			}
		}
		return settings;
	}

	/**
	 * The compiler settings of the real unit {@code owner.name}, of type {@code type}, in the default edition, where
	 * the session is, which a unit standing for it in the test's edition is compiled with (#744). Refused when the
	 * schema of the mocks cannot see them, rather than compiling it with the session's.
	 */
	private static Map<String, String> realCompilerSettings(Connection connection, String owner, String name,
			String type) throws SQLException {
		Map<String, String> settings = compilerSettings(connection, owner, name, type);
		if (settings.isEmpty()) {
			throw new IllegalStateException("the PL/SQL compiler settings of " + owner + "." + name + " (" + type
					+ ") cannot be read from ALL_PLSQL_OBJECT_SETTINGS, so the mocks cannot compile it in the test's"
					+ " edition as the real one is compiled");
		}
		return settings;
	}

	/**
	 * The compiler settings of the schema's unit {@code name} of type {@code type}, in the default edition, where the
	 * session is, which compiling it again in the test's edition keeps, or {@code null} for a unit that has none, as a
	 * view (#744). Compiled again with {@code REUSE SETTINGS} instead, a unit lost its {@code PLSQL_WARNINGS} in the
	 * edition on Oracle 12.2.
	 */
	private Map<String, String> unitCompilerSettings(Connection connection, String name, String type)
			throws SQLException {
		Map<String, String> settings = compilerSettings(connection, schema, name, type);
		return settings.isEmpty() ? null : settings;
	}

	/** {@code ALTER SESSION} setting {@code parameter} to {@code value}, as {@code ALL_PLSQL_OBJECT_SETTINGS} gives it. */
	private static String alterSession(String parameter, String value) {
		// a number or a boolean is refused quoted, with ORA-02017 or ORA-00922; a text, as PLSQL_WARNINGS's, needs it
		boolean bare = value.matches("-?\\d+") || value.equals("TRUE") || value.equals("FALSE");
		return "ALTER SESSION SET " + parameter + " = " + (bare ? value : "'" + value.replace("'", "''") + "'");
	}

	// ---------------------------------------------------------------- scripts

	/**
	 * Applies {@code script}, from {@code source}, in the test's edition, on a connection of the mocks' own: every
	 * statement is checked first, so a refused one applies none; then each runs, and a compilation error stops the
	 * script there, with the statements before it applied, until the edition goes. A spec replaced without its body
	 * leaves the body to compile against it in the edition, which it does at the end of the script, so that a body that
	 * no longer fits the spec fails here, rather than as {@code ORA-04063} at the first call.
	 */
	public void applyScript(String script, String source) {
		requireBegun();
		List<PlsqlScript.Statement> statements = PlsqlScript.parse(script, source);
		EditionScripts.requireAccepted(statements);
		try (Connection connection = connection()) {
			EditionScripts.requireEditioned(statements, schema, connection);
			for (PlsqlScript.Statement statement : statements) {
				requireNoStubs(statement);
			}
			for (PlsqlScript.Statement statement : statements) {
				long start = System.nanoTime();
				List<String> errors = compileInEdition(connection, statement.sql(), schema, statement.name(),
						statement.type());
				if (!errors.isEmpty()) {
					throw new IllegalStateException(statement.where() + ": " + statement.object() + " does not compile:\n  "
							+ String.join("\n  ", errors) + "\n" + statement.sql());
				}
				if (rewritable(statement)) {
					scriptedPackages.add(schema + "." + statement.name());
				}
				if (statement.type().startsWith("PACKAGE")) {
					dataSource.recompiled(schema + "." + statement.name(), "the script " + source);
				}
				MockLog.applied(statement, start);
			}
			for (PlsqlScript.Statement spec : specsWithoutBody(statements, connection)) {
				List<String> errors = compileInEdition(connection, "ALTER PACKAGE \"" + schema + "\".\"" + spec.name()
						+ "\" COMPILE BODY", schema, spec.name(), "PACKAGE BODY",
						unitCompilerSettings(connection, spec.name(), "PACKAGE BODY"));
				if (!errors.isEmpty()) {
					throw new IllegalStateException(spec.where() + ": the spec of " + schema + "." + spec.name()
							+ " replaced without its body leaves the body invalid in the test's edition, since the body"
							+ " does not fit it:\n  " + String.join("\n  ", errors) + "\nReplace the body in the same"
							+ " script, after the spec");
				}
			}
		} catch (SQLException e) {
			throw new IllegalStateException("failed to apply " + source + ": " + e.getMessage(), e);
		}
	}

	/** The specs {@code statements} replace without their bodies, of packages that have one. */
	private List<PlsqlScript.Statement> specsWithoutBody(List<PlsqlScript.Statement> statements, Connection connection)
			throws SQLException {
		List<PlsqlScript.Statement> specs = new ArrayList<>();
		for (PlsqlScript.Statement statement : statements) {
			if (statement.type().equals("PACKAGE") && statements.stream().noneMatch(
					other -> other.type().equals("PACKAGE BODY") && other.name().equals(statement.name()))) {
				try (PreparedStatement select = connection.prepareStatement("SELECT 1 FROM ALL_OBJECTS WHERE OWNER = ?"
						+ " AND OBJECT_NAME = ? AND OBJECT_TYPE = 'PACKAGE BODY'")) {
					select.setString(1, schema);
					select.setString(2, statement.name());
					try (ResultSet rows = select.executeQuery()) {
						if (rows.next()) {
							specs.add(statement);
						}
					}
				}
			}
		}
		return specs;
	}

	/** What a stub rewrites too: a package, or a standalone function or procedure. */
	private static boolean rewritable(PlsqlScript.Statement statement) {
		return statement.type().startsWith("PACKAGE") || statement.type().equals("FUNCTION")
				|| statement.type().equals("PROCEDURE");
	}

	/** A script replacing a package with stubs would undo them, and the stubs would count nothing. */
	private void requireNoStubs(PlsqlScript.Statement statement) {
		String pkg = schema + "." + statement.name();
		if (rewritable(statement) && stubsByPackage.containsKey(pkg)) {
			throw new IllegalStateException(statement.where() + ": " + pkg + " has stubs in this test, and replacing it"
					+ " with a script would undo them: a package has stubs or is replaced by a script in a test, not both");
		}
	}

	/** A stub rewrites the body as the default edition has it, which would undo what a script replaced. */
	private void requireNotScripted(RoutineMetadata routine) {
		String pkg = packageOf(routine);
		if (scriptedPackages.contains(pkg)) {
			throw new IllegalStateException(routine.qualifiedName() + ": " + pkg + " was replaced by a script in this"
					+ " test, and a stub would undo it, since it rewrites the body as the default edition has it: a"
					+ " package has stubs or is replaced by a script in a test, not both");
		}
	}

	// ---------------------------------------------------------------- %ROWTYPE records

	/**
	 * In a child edition, the driver cannot resolve {@code "SCHEMA".TABLE%ROWTYPE} and fails with {@code ORA-17060},
	 * while it resolves a package subtype of it. So the first time a record of a table is bound in the test's edition,
	 * a package with that subtype is compiled in the edition, by {@link #rowPackage}, and the record goes by the
	 * subtype's name from then on; the package goes with the edition. It is compiled in the schema of the mocks, whose packages have editions, and
	 * never in the table's, which may have none, and where nothing is written: the subtype takes the grant on the
	 * table that the routine taking the record already needs. Its name carries the edition's, so that no connection
	 * of the pool can hold the descriptor of the one of an earlier test, and a number, in the order the test binds
	 * the tables. The name comes from the core as the dictionary has it, whichever way the code wrote it, so one
	 * table is one name here.
	 */
	@Override
	public String nameOf(CompositeType type, String name) {
		if (edition == null) {
			return name;
		}
		return schema + "." + rowPackage(name, type) + ".ROW_T";
	}

	/**
	 * The package of the table {@code owner.table}, whose {@code %ROWTYPE} is {@code name}, compiled in the test's
	 * edition the first time a test needs it: {@code ROW_T}, the subtype the driver resolves, and {@code LITERAL_T}, a
	 * RECORD of the table's columns, each with its column's type, which a stub writes a {@code %ROWTYPE} as.
	 */
	private String rowPackage(String name, CompositeType type) {
		String current = edition;
		synchronized (rowTypes) {
			String known = rowTypes.get(name);
			if (known != null) {
				return known;
			}
			long start = System.nanoTime();
			// numbered as the tables come: no two tables of a test share a package, and none is compiled twice
			String pkg = "PENITENT_ROW_" + current.substring(PREFIX.length()) + "_" + (rowTypes.size() + 1);
			try (Connection connection = connection()) {
				String ddl = "CREATE OR REPLACE PACKAGE \"" + schema + "\"." + pkg + " AS\n  SUBTYPE ROW_T IS "
						+ name + ";\n" + literalOf(connection, name, type) + "END " + pkg + ";";
				List<String> errors = compileInEdition(connection, ddl, schema, pkg, "PACKAGE");
				if (!errors.isEmpty()) {
					throw new IllegalStateException("the subtype of " + name + " for the test's edition does not"
							+ " compile:\n  " + String.join("\n  ", errors) + "\n" + ddl);
				}
				rowTypes.put(name, pkg);
				MockLog.aliased(name, schema + "." + pkg + ".ROW_T", start);
				MockLog.generated(ddl);
				return pkg;
			} catch (SQLException e) {
				throw new IllegalStateException("failed to compile the subtype of " + name + " for the test's edition: "
						+ e.getMessage(), e);
			}
		}
	}

	/**
	 * {@code LITERAL_T}, the RECORD of the columns of a table's {@code %ROWTYPE}, each typed as its column; or of a
	 * cursor's, each typed as its column of a row of the cursor that the package holds, {@code ROW_V}, as a cursor's
	 * columns have no {@code %TYPE} of their own (#350). The cursor's columns are named as the core names them, which
	 * before 18c, as on Oracle 12.2, takes them from the arguments of their shape; without them, it is refused.
	 */
	private String literalOf(Connection connection, String name, CompositeType type) throws SQLException {
		if (!type.isCursorRowtype()) {
			return "  TYPE LITERAL_T IS RECORD (" + columnsOf(connection, type.schema(), type.simpleName()) + ");\n";
		}
		StringJoiner fields = new StringJoiner(", ");
		for (Dictionary.Attribute column : cursorColumns(connection, type)) {
			String field = "\"" + column.name() + "\"";
			fields.add(field + " ROW_V." + field + "%TYPE");
		}
		return "  ROW_V " + name + ";\n  TYPE LITERAL_T IS RECORD (" + fields + ");\n";
	}

	/**
	 * The columns of a cursor's {@code %ROWTYPE}, as the core reads them, named before 18c by the arguments of its own
	 * package or of a package mocked that takes it (#382); refused when the dictionary only names them {@code ATTR_1},
	 * {@code ATTR_2}..., as the core refuses them.
	 */
	private List<Dictionary.Attribute> cursorColumns(Connection connection, CompositeType type) {
		Dictionary dictionary = new Dictionary(connection);
		namers.forEach(namer -> dictionary.namedAlsoBy(namer.owner(), namer.name()));
		List<Dictionary.Attribute> columns = dictionary.attributesOf(CompositeType.Kind.PLSQL_RECORD,
				type.schema(), type.container(), List.of(type.simpleName())).getOrDefault(type.simpleName(), List.of());
		if (columns.isEmpty() || columns.stream().allMatch(c -> c.name().equals("ATTR_" + c.position()))) {
			throw new IllegalStateException(type.bindName() + " is a cursor's %ROWTYPE whose columns this database's"
					+ " dictionary does not name, as before Oracle 18c, so the mocks cannot write one: match it with"
					+ " any(), or run on Oracle 18c or later");
		}
		return columns;
	}

	/** The fields of {@code LITERAL_T}: the columns a {@code %ROWTYPE} of the table has, in its order, typed as they are. */
	private static String columnsOf(Connection connection, String owner, String table) throws SQLException {
		StringJoiner columns = new StringJoiner(", ");
		try (PreparedStatement select = connection.prepareStatement("SELECT COLUMN_NAME FROM ALL_TAB_COLUMNS WHERE"
				+ " OWNER = ? AND TABLE_NAME = ? AND COLUMN_ID IS NOT NULL ORDER BY COLUMN_ID")) {
			select.setString(1, owner);
			select.setString(2, table);
			try (ResultSet rows = select.executeQuery()) {
				while (rows.next()) {
					String column = "\"" + rows.getString(1) + "\"";
					columns.add(column + " \"" + owner + "\".\"" + table + "\"." + column + "%TYPE");
				}
			}
		}
		return columns.toString();
	}

	// ---------------------------------------------------------------- builders, below 18c

	/**
	 * The builders of a package's types: the package, as PL/SQL names it, the RECORDs it builds, and the nested table
	 * each {@code INDEX BY}'s builder takes its elements as, by the type's name, empty for one it does not build.
	 */
	private record Builders(String name, java.util.Set<String> records, Map<String, String> lists) {
	}

	/** The {@link PlsqlLiterals.Mark} of {@code owner.pkg.type}, a RECORD or an {@code INDEX BY}, by its builder. */
	private PlsqlLiterals.Mark built(Connection connection, String owner, String pkg, String type) throws SQLException {
		return built(connection, owner, pkg, type, null);
	}

	/** As above, an {@code INDEX BY}'s with its element's type, as the dictionary declares it (#649). */
	private PlsqlLiterals.Mark built(Connection connection, String owner, String pkg, String type, String elementType)
			throws SQLException {
		Builders built = buildersOf(connection, owner, pkg);
		String builder = built.name() + "." + PlsqlLiterals.quoted(List.of(type));
		if (built.records().contains(type)) {
			return new PlsqlLiterals.Mark(builder, false, fieldTypes(connection, List.of(owner, pkg, type)));
		}
		String list = built.lists().get(type);
		if (list == null || list.isEmpty()) {
			throw new IllegalStateException(PlsqlLiterals.quoted(List.of(owner, pkg, type)) + (list == null
					? " is neither a RECORD nor an INDEX BY the dictionary describes"
					: " is an INDEX BY whose elements are of a type") + ", which a stub cannot write below Oracle 18c so"
					+ " far, as it has no qualified expressions: match it with any(), or run on Oracle 18c or later");
		}
		return PlsqlLiterals.Mark.built(builder, built.name() + "." + list, elementType);
	}

	/**
	 * Below Oracle 18c, which has no qualified expressions (#344): the package of builders of the types of
	 * {@code owner.pkg}, compiled in the test's edition the first time a stub needs one of them, with a builder for
	 * each RECORD and each {@code INDEX BY} of the package, named as the type, so that a value is written as from 18c
	 * on, with the builder's package in front. A RECORD's builder takes each field in its order, typed by
	 * {@code %TYPE} as the field is, and assigns them; an {@code INDEX BY}'s takes its elements as a nested table, which
	 * has a constructor, of the widest type of the element's family, and assigns them from 1, which converts each to
	 * the element's type as a qualified expression does. The package has them all at once, and is never replaced, so
	 * no mocked body compiled against it goes invalid; it goes with the edition. Its name carries the edition's, as
	 * those of {@link #rowPackage} do, and a number, in the order the test needs the packages.
	 */
	private Builders buildersOf(Connection connection, String owner, String pkg) throws SQLException {
		String source = PlsqlLiterals.quoted(List.of(owner, pkg));
		synchronized (builders) {
			Builders known = builders.get(source);
			if (known != null) {
				return known;
			}
			long start = System.nanoTime();
			String name = "PENITENT_BUILD_" + edition.substring(PREFIX.length()) + "_" + (builders.size() + 1);
			StringBuilder spec = new StringBuilder("CREATE OR REPLACE PACKAGE \"" + schema + "\"." + name + " AS\n  TYPE "
					+ PlsqlLiterals.KEYS + " IS TABLE OF PLS_INTEGER;\n  TYPE " + PlsqlLiterals.TEXT_KEYS
					+ " IS TABLE OF VARCHAR2(32767);\n");
			StringBuilder body = new StringBuilder("CREATE OR REPLACE PACKAGE BODY \"" + schema + "\"." + name + " AS\n");
			java.util.Set<String> records = new java.util.HashSet<>();
			Map<String, String> lists = new HashMap<>();
			List<String[]> types;
			List<String[]> fields;
			List<String[]> collections;
			// in the edition, where the package of a %ROWTYPE's RECORD is
			EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + edition);
			try {
				types = rows(connection, "SELECT TYPE_NAME, TYPECODE FROM ALL_PLSQL_TYPES WHERE OWNER = ? AND"
						+ " PACKAGE_NAME = ? ORDER BY TYPE_NAME", owner, pkg);
				fields = rows(connection, "SELECT TYPE_NAME, ATTR_NAME FROM ALL_PLSQL_TYPE_ATTRS WHERE OWNER = ? AND"
						+ " PACKAGE_NAME = ? ORDER BY TYPE_NAME, ATTR_NO", owner, pkg);
				collections = rows(connection, "SELECT TYPE_NAME, INDEX_BY, ELEM_TYPE_NAME, ELEM_TYPE_OWNER,"
						+ " ELEM_TYPE_PACKAGE FROM ALL_PLSQL_COLL_TYPES WHERE OWNER = ? AND PACKAGE_NAME = ?"
						+ " ORDER BY TYPE_NAME", owner, pkg);
			} finally {
				EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + defaultEdition);
			}
			int number = 0;
			for (String[] type : types) {
				String typeName = type[0];
				String plsql = PlsqlLiterals.quoted(List.of(owner, pkg, typeName));
				String builder = PlsqlLiterals.quoted(List.of(typeName));
				if ("PL/SQL RECORD".equals(type[1])) {
					String anchor = "PENITENT_RECORD_" + ++number;
					StringJoiner parameters = new StringJoiner(", ");
					StringBuilder assigned = new StringBuilder();
					int field = 0;
					for (String[] each : fields) {
						if (each[0].equals(typeName)) {
							String quotedField = PlsqlLiterals.quoted(List.of(each[1]));
							parameters.add("p_" + ++field + " " + anchor + "." + quotedField + "%TYPE");
							assigned.append("      l_value.").append(quotedField).append(" := p_").append(field)
									.append(";\n");
						}
					}
					String signature = "  FUNCTION " + builder + "(" + parameters + ") RETURN " + plsql;
					spec.append("  ").append(anchor).append(' ').append(plsql).append(";\n").append(signature)
							.append(";\n");
					body.append(signature).append(" IS\n    l_value ").append(plsql).append(";\n  BEGIN\n")
							.append(assigned).append("    RETURN l_value;\n  END ").append(builder).append(";\n");
					records.add(typeName);
					continue;
				}
				String[] collection = collections.stream().filter(row -> row[0].equals(typeName)).findFirst()
						.orElse(null);
				if (collection == null || collection[1] == null) {
					continue;
				}
				String element = elementOf(collection[2], collection[3], collection[4]);
				boolean byText = collection[1].contains("CHAR");
				if (element == null || !byText && !"PLS_INTEGER".equals(collection[1])
						&& !"BINARY_INTEGER".equals(collection[1])) {
					// no builder: a stub of it is refused, with the reason
					lists.put(typeName, "");
					continue;
				}
				String list = "PENITENT_LIST_" + ++number;
				lists.put(typeName, list);
				// the keys, of a Map (#227), after the elements; without them, from 1; an INDEX BY VARCHAR2's, texts,
				// always given
				String signature = "  FUNCTION " + builder + "(p_elements " + list + ", p_keys "
						+ (byText ? PlsqlLiterals.TEXT_KEYS : PlsqlLiterals.KEYS) + " DEFAULT NULL) RETURN " + plsql;
				spec.append("  TYPE ").append(list).append(" IS TABLE OF ").append(element).append(";\n")
						.append(signature).append(";\n");
				body.append(signature).append(" IS\n    l_value ").append(plsql).append(";\n  BEGIN\n")
						.append("    FOR l_index IN 1 .. p_elements.COUNT LOOP\n")
						.append("      IF p_keys IS NULL THEN\n        l_value(l_index) := p_elements(l_index);\n")
						.append("      ELSE\n        l_value(p_keys(l_index)) := p_elements(l_index);\n      END IF;\n")
						.append("    END LOOP;\n")
						.append("    RETURN l_value;\n  END ").append(builder).append(";\n");
			}
			spec.append("END ").append(name).append(";");
			body.append("END ").append(name).append(";");
			for (String[] unit : new String[][] { { spec.toString(), "PACKAGE" }, { body.toString(), "PACKAGE BODY" } }) {
				List<String> errors = compileInEdition(connection, unit[0], schema, name, unit[1]);
				if (!errors.isEmpty()) {
					throw new IllegalStateException("the builders of the types of " + source + " for the test's edition,"
							+ " which Oracle below 18c needs for want of qualified expressions, do not compile:\n  "
							+ String.join("\n  ", errors) + "\n" + unit[0]);
				}
			}
			Builders built = new Builders("\"" + schema + "\"." + name, records, lists);
			builders.put(source, built);
			MockLog.built(source, schema + "." + name, start);
			MockLog.generated(spec + "\n" + body);
			return built;
		}
	}

	/**
	 * The type of the elements of an {@code INDEX BY}'s builder, as the dictionary gives the element's: a RECORD, an
	 * object type or a collection by its name; a scalar by the widest type of its family, which loses nothing of a
	 * literal of it; {@code null} for one of no family here.
	 */
	private static final String ROWTYPE = "%ROWTYPE";

	private static String elementOf(String name, String owner, String pkg) {
		if (owner != null && pkg == null && name.endsWith(ROWTYPE)) {
			// a table's row, which the dictionary names TABLE%ROWTYPE: the table quoted, not the attribute (#227)
			return PlsqlLiterals.quoted(List.of(owner, name.substring(0, name.length() - ROWTYPE.length()))) + ROWTYPE;
		}
		if (owner != null) {
			return PlsqlLiterals.quoted(pkg == null ? List.of(owner, name) : List.of(owner, pkg, name));
		}
		return switch (name) {
			case "VARCHAR2", "VARCHAR", "CHAR", "LONG" -> "VARCHAR2(32767)";
			case "NVARCHAR2", "NCHAR" -> "NVARCHAR2(16383)";
			case "RAW", "LONG RAW" -> "RAW(32767)";
			case "NUMBER", "FLOAT", "INTEGER", "PL/SQL PLS INTEGER", "PL/SQL BINARY INTEGER" -> "NUMBER";
			case "BINARY_FLOAT", "BINARY_DOUBLE" -> "BINARY_DOUBLE";
			case "DATE" -> "DATE";
			case "TIMESTAMP" -> "TIMESTAMP(9)";
			case "TIMESTAMP WITH TIME ZONE" -> "TIMESTAMP(9) WITH TIME ZONE";
			case "TIMESTAMP WITH LOCAL TIME ZONE" -> "TIMESTAMP(9) WITH LOCAL TIME ZONE";
			case "INTERVAL DAY TO SECOND" -> "INTERVAL DAY(9) TO SECOND(9)";
			case "INTERVAL YEAR TO MONTH" -> "INTERVAL YEAR(9) TO MONTH";
			case "CLOB", "NCLOB", "BLOB" -> name;
			case "PL/SQL BOOLEAN" -> "BOOLEAN";
			default -> null;
		};
	}

	/** The package body, or the standalone routine, as the database has it, in the default edition. */
	private String source(RoutineMetadata routine) {
		String pkg = packageOf(routine);
		try (Connection connection = connection();
				PreparedStatement select = connection.prepareStatement("SELECT TEXT FROM ALL_SOURCE WHERE OWNER = ?"
						+ " AND NAME = ? AND TYPE = ? ORDER BY LINE")) {
			select.setString(1, routine.schema());
			select.setString(2, unitName(routine));
			select.setString(3, unitType(routine));
			StringBuilder text = new StringBuilder();
			try (ResultSet rows = select.executeQuery()) {
				while (rows.next()) {
					text.append(rows.getString(1));
				}
			}
			if (text.isEmpty()) {
				throw new IllegalStateException(pkg + " has no " + unitType(routine).toLowerCase(Locale.ROOT)
						+ " to mock, or it cannot be read from ALL_SOURCE");
			}
			String firstLine = text.toString().lines().findFirst().orElse("").toUpperCase(Locale.ROOT);
			if (firstLine.matches(".*\\bWRAPPED\\s*$")) {
				throw new IllegalStateException(pkg + " has a wrapped source, which cannot be parsed, so it cannot be"
						+ " mocked");
			}
			return "CREATE OR REPLACE " + text;
		} catch (SQLException e) {
			throw new IllegalStateException("failed to read the body of " + pkg + ": " + e.getMessage(), e);
		}
	}

	// ---------------------------------------------------------------- verification

	/**
	 * Counts the recorded calls that match {@code invocation}. A value matched is encoded as a call would send it, as
	 * in a stub, and bound to the query rather than written in it: each recorded argument is read back with its own
	 * type, and text, a LOB and bytes, which the recording keeps as text and hex digits, are compared as a
	 * {@code CLOB}, which no length overflows.
	 */
	public void verify(Invocation invocation, int times) {
		RoutineMetadata routine = routineOf(invocation);
		invocation = resolved(routine, invocation, true);
		requireStubbed(routine);
		Map<String, Matcher> byParameter = byParameter(routine, invocation);
		Map<String, String> serializers = serializers(routine);
		requireMatchable(routine, byParameter, serializers);
		Map<String, Integer> javaIndexes = javaIndexes(routine, invocation);
		RoutineInvocationHandler handler = Views.handlerOf(describerOf(invocation.mock()));
		StringBuilder sql = new StringBuilder(" FROM PENITENT_MOCK_CALLS WHERE EDITION_NAME = ? AND ROUTINE = ?");
		List<Bind> binds = new ArrayList<>();
		String key = BodyRewriter.callKey(routine);
		// what each argument compared in Java takes, by its index in the recording
		Map<Integer, Check> checks = new LinkedHashMap<>();
		int calls;
		String actual;
		try (Connection connection = connection()) {
			int index = 0;
			for (RoutineMetadata.Argument parameter : routine.parameters()) {
				if (!parameter.isIn()) {
					continue;
				}
				Matcher matcher = byParameter.get(parameter.name());
				String recorded = recorded(parameter, index);
				String serializer = serializers.get(parameter.name());
				if (serializer != null) {
					// recorded as {"v": json}, or {} for SQL NULL (see BodyRewriter.recordedComposite): the value
					// expected written as JSON by the same function
					Object value = matcher instanceof Matcher.EqualIgnoring ignoring ? ignoring.value()
							: matcher instanceof Matcher.Equal equal ? equal.value() : null;
					if (value != null) {
						// what the matcher and the classes leave out removed from both sides (#322): the recorded
						// call is whole, as it cannot know the matcher a later verify uses. Compared as text, as the
						// stubs compare it, both sides written by the same function, read whole in Java (#345)
						int javaIndex = javaIndexes.get(parameter.name());
						String leftOut = leftOut(routine, handler, invocation.method(), javaIndex,
								matcher instanceof Matcher.EqualIgnoring ignoring ? ignoring.fields() : List.of(), value,
								connection);
						Object encoded = handler.encodeParameter(invocation.method(), javaIndex, value, connection);
						String written = serialized(connection, serializer, literal(encoded, parameter, connection),
								leftOut);
						checks.put(index, element -> {
							String json = compositeOf(element);
							return json != null
									&& written.equals(leftOut == null ? json : stripped(connection, json, leftOut));
						});
					} else if (matcher instanceof Matcher.IsNull || matcher instanceof Matcher.Equal) {
						sql.append(" AND NOT JSON_EXISTS(ARGS, '$[").append(index).append("].v')");
					}
					index++;
					continue;
				}
				if (parameter.isJson()) {
					// recorded as {"v": document}, or {} for SQL NULL (see BodyRewriter.recordedJson): compared as
					// documents, object with object, and NULL by the member's absence, apart from the JSON null
					boolean byValue = matcher instanceof Matcher.Equal equal && equal.value() != null;
					if (byValue) {
						sql.append(" AND JSON_EQUAL(JSON_QUERY(ARGS, '$[").append(index)
								.append("]' RETURNING CLOB), JSON_OBJECT('v' VALUE JSON(?) RETURNING CLOB))");
						binds.add(expected(parameter, handler.encodeParameter(invocation.method(),
								javaIndexes.get(parameter.name()), ((Matcher.Equal) matcher).value(), connection))::bind);
					} else if (matcher instanceof Matcher.IsNull || matcher instanceof Matcher.Equal) {
						sql.append(" AND NOT JSON_EXISTS(ARGS, '$[").append(index).append("].v')");
					}
					index++;
					continue;
				}
				if (matcher instanceof Matcher.Equal equal && equal.value() != null
						&& handler.sendsJsonDocument(invocation.method(), javaIndexes.get(parameter.name()))) {
					// a JSON document in a VARCHAR2 or a CLOB, a PlsqlJson or a value converted to one, recorded as its
					// text: compared by document, as the stubs compare it (see JsonDocuments), a text that
					// is not JSON matching none (#325)
					if (BodyRewriter.national(parameter)) {
						throw new IllegalStateException(routine.qualifiedName() + ": verify does not match a JSON document in "
								+ parameter.name() + ", a " + parameter.dataType() + ", which the calls record as the"
								+ " hexadecimal of its bytes, not as text: give it any(), or match it in a stub");
					}
					String document = (String) expected(parameter, handler.encodeParameter(invocation.method(),
							javaIndexes.get(parameter.name()), equal.value(), connection)).value();
					checks.put(index, element -> sameDocument(connection, textOf(element), document));
				} else if (matcher instanceof Matcher.Equal equal && equal.value() != null) {
					Expected expected = expected(parameter, parameter.isBoolean() ? equal.value()
							: handler.encodeParameter(invocation.method(), javaIndexes.get(parameter.name()),
									equal.value(), connection));
					if (expected.text()) {
						String text = (String) expected.value();
						checks.put(index, element -> text.equals(textOf(element)));
					} else {
						sql.append(" AND ").append(guarded(recorded)).append(" = ?");
						guard(binds, key);
						binds.add(expected::bind);
					}
				} else if (recorded == null) {
					// text, which only Java reads whole on every version: NULL is the JSON null
					if (matcher instanceof Matcher.IsNull || matcher instanceof Matcher.Equal) {
						checks.put(index, element -> textOf(element) == null);
					}
				} else {
					String check = matcher == null ? null : matcher.condition(guarded(recorded));
					if (check != null) {
						sql.append(" AND ").append(check);
						guard(binds, key);
					}
				}
				index++;
			}
			try (PreparedStatement count = connection.prepareStatement((checks.isEmpty() ? "SELECT COUNT(*)"
					: "SELECT ARGS") + sql)) {
				count.setString(1, edition);
				count.setString(2, key);
				for (int i = 0; i < binds.size(); i++) {
					binds.get(i).bind(count, i + 3);
				}
				try (ResultSet rows = count.executeQuery()) {
					calls = checks.isEmpty() ? rows.next() ? rows.getInt(1) : 0 : matching(rows, checks);
				}
			}
			actual = calls == times ? null : callsOf(connection, routine, invocation);
		} catch (SQLException e) {
			throw new IllegalStateException("failed to read the calls of " + routine.qualifiedName() + ": "
					+ e.getMessage(), e);
		}
		if (calls == times) {
			MockLog.verified(MockLog.call(routine.qualifiedName(), invocation.matchers()), times);
			return;
		}
		StringJoiner expected = new StringJoiner(", ", "(", ")");
		invocation.matchers().forEach(matcher -> expected.add(matcher.toString()));
		throw new AssertionError(routine.qualifiedName() + expected + " was expected " + timesOf(times)
				+ " in this test, and was called "
				+ timesOf(calls) + ". " + actual);
	}

	/** The calls a failed verification lists at most: a loop's calls would flood the message. */
	private static final int CALLS_SHOWN = 10;

	/** A value is cut beyond this many characters, with its length. */
	private static final int VALUE_SHOWN = 100;

	/**
	 * The calls the routine got in this test, for a failed verification (#148): the first {@link #CALLS_SHOWN}, in
	 * their order, each in the form the expected side shows it, so that {@code 'CE'} stands beside {@code 'ce'}. In the
	 * order of the Java method, as the expected side, with a pure {@code OUT}, which has nothing coming in, as
	 * {@code (OUT)}. In the order the calls were recorded: by {@code CALLED_AT}, a {@code TIMESTAMP(6)} that no two
	 * calls shared when measured, even from a PL/SQL loop, since each record commits; then by {@code ROWID}.
	 */
	private String callsOf(Connection connection, RoutineMetadata routine, Invocation invocation)
			throws SQLException {
		String where = " FROM PENITENT_MOCK_CALLS WHERE EDITION_NAME = ? AND ROUTINE = ?";
		int total;
		try (PreparedStatement count = connection.prepareStatement("SELECT COUNT(*)" + where)) {
			count.setString(1, edition);
			count.setString(2, BodyRewriter.callKey(routine));
			try (ResultSet rows = count.executeQuery()) {
				rows.next();
				total = rows.getInt(1);
			}
		}
		if (total == 0) {
			return routine.qualifiedName() + " was not called at all in this test";
		}
		StringBuilder shown = new StringBuilder("The calls of " + routine.qualifiedName() + " in this test, in order:");
		try (PreparedStatement first = connection.prepareStatement("SELECT ARGS" + where
				+ " ORDER BY CALLED_AT, ROWID FETCH FIRST " + CALLS_SHOWN + " ROWS ONLY")) {
			first.setString(1, edition);
			first.setString(2, BodyRewriter.callKey(routine));
			try (ResultSet rows = first.executeQuery()) {
				int number = 0;
				while (rows.next()) {
					shown.append("\n  ").append(++number).append(". ")
							.append(arguments(routine, invocation, rows.getString(1)));
				}
			}
		}
		if (total > CALLS_SHOWN) {
			shown.append("\n  ... and ").append(total - CALLS_SHOWN).append(" more");
		}
		return shown.toString();
	}

	/** One recorded call's arguments, {@code ARGS} being the JSON array the mocked body recorded. */
	private static String arguments(RoutineMetadata routine, Invocation invocation, String args) {
		List<?> values = (List<?>) JsonCodec.read(args, List.class);
		List<RoutineMetadata.Argument> recorded = routine.parameters().stream()
				.filter(RoutineMetadata.Argument::isIn).toList();
		Method method = invocation.method();
		Parameter[] javaParameters = method.getParameters();
		StringJoiner joined = new StringJoiner(", ", "(", ")");
		for (int i = 0; i < javaParameters.length; i++) {
			RoutineMetadata.Argument parameter = argumentOf(routine, method, javaParameters, i);
			int index = recorded.indexOf(parameter);
			joined.add(index < 0 ? "(OUT)" : recordedValue(parameter, values.get(index)));
		}
		return joined.toString();
	}

	/**
	 * A recorded value as the expected side shows one: text in quotes, a number, {@code null}, {@code TRUE} and
	 * {@code FALSE}. A date, a timestamp and an interval are the ISO text {@code JSON_ARRAY} recorded, in quotes; a
	 * {@code JSON} argument, recorded as {@code {"v": document}}, is its document as text, or {@code null} for SQL
	 * {@code NULL}; an object type, a collection or a record is not recorded (see {@link BodyRewriter#NOT_RECORDED}).
	 */
	private static String recordedValue(RoutineMetadata.Argument parameter, Object value) {
		if (BodyRewriter.composite(parameter)) {
			// recorded as {"v": json}, or {} for SQL NULL, when the mocks write it as JSON (see BodyRewriter)
			if (value instanceof Map<?, ?> member) {
				return member.containsKey("v") ? jsonOf(shown(member.get("v"))) : "null";
			}
			return BodyRewriter.NOT_RECORDED;
		}
		if (parameter.isJson()) {
			// a JSON document of the JSON array, written alone: [document] without its brackets
			return value instanceof Map<?, ?> member && member.containsKey("v")
					? text(jsonOf(member.get("v"))) : "null";
		}
		if (value == null) {
			return "null";
		}
		if (parameter.isBoolean() || value instanceof Boolean) {
			// recorded as 'true' or 'false' before 23ai's SQL BOOLEAN (see BodyRewriter)
			return Boolean.parseBoolean(value.toString()) ? "TRUE" : "FALSE";
		}
		if (value instanceof java.math.BigDecimal number) {
			return number.toPlainString();
		}
		if (value instanceof String hex && BodyRewriter.national(parameter)) {
			// recorded as the hexadecimal of its AL16UTF16 bytes (see BodyRewriter)
			return text(new String(java.util.HexFormat.of().parseHex(hex), java.nio.charset.StandardCharsets.UTF_16BE));
		}
		return value instanceof String text ? text(text) : text(jsonOf(value));
	}

	/**
	 * A composite as the mocks wrote it as JSON, with each national text, written as {@code {"$nchar": hexadecimal}}
	 * (see {@link #NATIONAL}), as its text.
	 */
	private static Object shown(Object json) {
		if (json instanceof Map<?, ?> map) {
			if (map.size() == 1 && map.get(NATIONAL) instanceof String hex) {
				return new String(java.util.HexFormat.of().parseHex(hex), java.nio.charset.StandardCharsets.UTF_16BE);
			}
			Map<Object, Object> shown = new LinkedHashMap<>();
			map.forEach((key, member) -> shown.put(key, shown(member)));
			return shown;
		}
		if (json instanceof List<?> list) {
			return list.stream().map(MockSession::shown).collect(java.util.stream.Collectors.toList());
		}
		return json;
	}

	/** Text in quotes, as the mocks write it, cut beyond {@link #VALUE_SHOWN} characters with its length. */
	private static String text(String text) {
		return text.length() <= VALUE_SHOWN ? PlsqlLiterals.of(text)
				: PlsqlLiterals.of(text.substring(0, VALUE_SHOWN)) + "... (" + text.length() + " characters)";
	}

	private static String jsonOf(Object value) {
		String array = JsonCodec.text(java.util.Arrays.asList(value));
		return array.substring(1, array.length() - 1);
	}

	/**
	 * An IN argument of a composite type the mocks write as JSON (see {@link #serializerOf}) is matched by value, or
	 * with {@code isNull()}; any other argument of an object type, a collection or a record with {@code any()} only,
	 * so far: a recorded call does not hold its value. Anything else is refused now, rather than failing to compile, or
	 * counting calls wrong. An OUT value of one is set, not matched: see {@link #written}.
	 */
	private static void requireMatchable(RoutineMetadata routine, Map<String, Matcher> byParameter,
			Map<String, String> serializers) {
		for (RoutineMetadata.Argument parameter : routine.parameters()) {
			Matcher matcher = byParameter.get(parameter.name());
			if (matcher instanceof Matcher.EqualIgnoring && !BodyRewriter.composite(parameter)) {
				throw new IllegalStateException(routine.qualifiedName() + ": " + parameter.name() + " is of "
						+ parameter.dataType() + ", which has no fields to ignore: eqIgnoringFields() matches an object"
						+ " type, a record or a collection of them; give it eq() or a plain value");
			}
			if (matcher == null || matcher instanceof Matcher.Any || matcher instanceof Matcher.Out
					|| !BodyRewriter.composite(parameter)) {
				continue;
			}
			boolean isNull = matcher instanceof Matcher.IsNull
					|| matcher instanceof Matcher.Equal equal && equal.value() == null;
			if (isNull && !nullable(parameter) && serializers.containsKey(parameter.name())) {
				throw new IllegalStateException(routine.qualifiedName() + ": " + parameter.name() + " is a record,"
						+ " which is never NULL in PL/SQL: give it a value, or any()");
			}
			if (serializers.containsKey(parameter.name()) && "IN".equals(parameter.inOut())
					&& (matcher instanceof Matcher.Equal || matcher instanceof Matcher.IsNull
							|| matcher instanceof Matcher.EqualIgnoring)) {
				continue;
			}
			throw new IllegalStateException(routine.qualifiedName() + ": " + parameter.name() + " is of "
					+ parameter.dataType() + ", which the mocks match with any() only, so far: write any() for it,"
					+ " and match the other arguments by value");
		}
	}

	// ---------------------------------------------------------------- composites as JSON

	/** For each IN parameter of {@code routine} of a composite type the mocks write as JSON, the function that does. */
	private Map<String, String> serializers(RoutineMetadata routine) {
		Map<String, String> found = new HashMap<>();
		for (RoutineMetadata.Argument parameter : routine.parameters()) {
			if (parameter.isIn() && BodyRewriter.composite(parameter)) {
				String serializer = serializerOf(parameter);
				if (serializer != null) {
					found.put(parameter.name(), serializer);
				}
			}
		}
		return found;
	}

	/**
	 * A type as PL/SQL names it: an object type or a collection of the schema, a record or a collection of a package,
	 * or the {@code %ROWTYPE} of a table or a view.
	 */
	private record TypeRef(String owner, String pkg, String name, boolean rowtype) {

		String plsql() {
			if (rowtype) {
				return PlsqlLiterals.quoted(List.of(owner, name)) + "%ROWTYPE";
			}
			if (pkg != null && name.endsWith("%ROWTYPE")) {
				// a cursor's %ROWTYPE, the suffix outside the quotes (#350)
				return PlsqlLiterals.quoted(List.of(owner, pkg, name.substring(0, name.length() - "%ROWTYPE".length())))
						+ "%ROWTYPE";
			}
			return PlsqlLiterals.quoted(pkg == null ? List.of(owner, name) : List.of(owner, pkg, name));
		}

		/**
		 * The type of an attribute, a field, a column or an element, as the dictionary gives it; {@code null} for a
		 * scalar, which has no owner. A {@code %ROWTYPE} element is named {@code TABLE%ROWTYPE}.
		 */
		static TypeRef of(String owner, String pkg, String name) {
			if (owner == null) {
				return null;
			}
			if (pkg == null && name.endsWith("%ROWTYPE")) {
				return new TypeRef(owner, null, name.substring(0, name.length() - "%ROWTYPE".length()), true);
			}
			return new TypeRef(owner, pkg, name, false);
		}
	}

	/**
	 * The function that writes a type as JSON, empty for a type the mocks do not write; and whether a value of the type
	 * can be {@code NULL} as a whole, which a record cannot be in PL/SQL.
	 */
	private record Serializer(String function, boolean nullable) {
	}

	/**
	 * The function that writes a value of {@code parameter}'s type as JSON, or {@code null} for a type the mocks do
	 * not write so far (see {@link #serializerOf(Connection, TypeRef)}).
	 */
	private String serializerOf(RoutineMetadata.Argument parameter) {
		TypeRef type = typeOf(parameter);
		if (type == null) {
			return null;
		}
		synchronized (serializers) {
			try (Connection connection = connection()) {
				Serializer serializer = serializerOf(connection, type);
				return serializer == null ? null : serializer.function();
			} catch (SQLException e) {
				throw new IllegalStateException("failed to compile the JSON writer of " + type.plsql() + " for the test's"
						+ " edition: " + e.getMessage(), e);
			}
		}
	}

	/** The type of a composite parameter, or {@code null} for one the mocks do not write, as a cursor. */
	private static TypeRef typeOf(RoutineMetadata.Argument parameter) {
		if (parameter.typeOwner() == null || parameter.isCursor()) {
			return null;
		}
		if (parameter.typeSubname() != null) {
			// a cursor's %ROWTYPE: the package's type CURSOR%ROWTYPE (#350)
			String name = "ROWTYPE".equals(parameter.plsType()) ? parameter.typeSubname() + "%ROWTYPE"
					: parameter.typeSubname();
			return new TypeRef(parameter.typeOwner(), parameter.typeName(), name, false);
		}
		if ("PL/SQL RECORD".equals(parameter.dataType())) {
			return "ROWTYPE".equals(parameter.plsType())
					? new TypeRef(parameter.typeOwner(), null, parameter.typeName(), true) : null;
		}
		return new TypeRef(parameter.typeOwner(), null, parameter.typeName(), false);
	}

	/** Whether a value of {@code parameter}'s type can be {@code NULL} as a whole: a record cannot. */
	private static boolean nullable(RoutineMetadata.Argument parameter) {
		return !"PL/SQL RECORD".equals(parameter.dataType());
	}

	/**
	 * The function that writes a value of {@code type} as JSON, compiled in the test's edition the first time a test
	 * needs it, with those of the types it holds, or {@code null} for a type the mocks do not write so far. An object
	 * type, final, a record and a {@code %ROWTYPE} hold each attribute, field or column by its name, in their order, a
	 * {@code NULL} one as {@code null}; a nested table or a VARRAY, each element in order, a {@code NULL} one as
	 * {@code null}, and a gap of a nested table skipped, as Java reads it. An {@code INDEX BY} is not written so far.
	 * An attribute or an element is a scalar (see {@link #written}), or a type the mocks write, by its own function. A
	 * {@code NULL} value is SQL {@code NULL}. The same function writes a stub's value and the argument it is compared
	 * with, and a recorded call's, so that two values are equal when their JSON is the same text.
	 */
	private Serializer serializerOf(Connection connection, TypeRef type) throws SQLException {
		String key = type.plsql();
		Serializer known = serializers.get(key);
		if (known != null) {
			return known.function().isEmpty() ? null : known;
		}
		Generated code = serializerCode(connection, type);
		if (code == null) {
			serializers.put(key, new Serializer("", false));
			return null;
		}
		// numbered as the types come, those a type holds first: no two types of a test share a package, and none is
		// compiled twice
		String pkg = "PENITENT_JSON_" + edition.substring(PREFIX.length()) + "_" + (serializers.size() + 1);
		String spec = "CREATE OR REPLACE PACKAGE \"" + schema + "\"." + pkg + " AS\n  FUNCTION SERIALIZED(p_value "
				+ key + ") RETURN CLOB;\nEND " + pkg + ";";
		String body = "CREATE OR REPLACE PACKAGE BODY \"" + schema + "\"." + pkg + " AS\n" + HEX_FUNCTIONS
				+ code.declarations()
				+ "\n  FUNCTION SERIALIZED(p_value " + key + ") RETURN CLOB IS\n" + code.code() + "  END SERIALIZED;\nEND "
				+ pkg + ";";
		for (String[] unit : new String[][] { { spec, "PACKAGE" }, { body, "PACKAGE BODY" } }) {
			List<String> errors = compileInEdition(connection, unit[0], schema, pkg, unit[1]);
			if (!errors.isEmpty()) {
				throw new IllegalStateException("the JSON writer of " + key + " for the test's edition does not"
						+ " compile:\n  " + String.join("\n  ", errors) + "\n" + unit[0]);
			}
		}
		Serializer serializer = new Serializer("\"" + schema + "\"." + pkg + ".SERIALIZED", code.nullable());
		serializers.put(key, serializer);
		MockLog.generated(spec + "\n" + body);
		return serializer;
	}

	/**
	 * The declarations and the body of a serializer, from {@code IS} on, whether its type can be NULL, and the functions
	 * the body calls, for the package's body.
	 */
	private record Generated(String code, boolean nullable, String declarations) {
	}

	/** An attribute, a field or a column: its name, and its type, a scalar's name or a {@link TypeRef}. */
	private record Member(String name, String scalar, TypeRef type) {
	}

	/**
	 * The code of the serializer of {@code type}, or {@code null} when the mocks do not write it so far: an object type
	 * that is not final, whose value may be of a subtype, or one with no attributes; a REF; or an attribute, a field, a
	 * column or an element of a type {@link #written} does not write, and that is not a type the mocks write.
	 */
	private Generated serializerCode(Connection connection, TypeRef type) throws SQLException {
		if (type.rowtype()) {
			List<Member> columns = new ArrayList<>();
			for (String[] row : rows(connection, "SELECT COLUMN_NAME, DATA_TYPE, DATA_TYPE_OWNER, NULL FROM"
					+ " ALL_TAB_COLUMNS WHERE OWNER = ? AND TABLE_NAME = ? AND COLUMN_ID IS NOT NULL ORDER BY COLUMN_ID",
					type.owner(), type.name())) {
				columns.add(new Member(row[0], row[1], TypeRef.of(row[2], null, row[1])));
			}
			return members(connection, columns, false);
		}
		if (type.pkg() != null) {
			List<String[]> found = rows(connection, "SELECT TYPECODE, NULL, NULL, NULL FROM ALL_PLSQL_TYPES WHERE"
					+ " OWNER = ? AND PACKAGE_NAME = ? AND TYPE_NAME = ?", type.owner(), type.pkg(), type.name());
			if (found.isEmpty()) {
				return null;
			}
			if ("CURSOR ROWTYPE".equals(found.get(0)[0])) {
				// a cursor's %ROWTYPE: its columns as the core reads them, named before 18c too, or none (#350)
				List<Member> columns = new ArrayList<>();
				List<Dictionary.Attribute> described;
				try {
					described = cursorColumns(connection, CompositeType.cursorRowtype(type.owner(), type.pkg(),
							type.name()));
				} catch (IllegalStateException unnamed) {
					return null;
				}
				for (Dictionary.Attribute column : described) {
					if (column.modifier() != null) {
						return null;
					}
					columns.add(new Member(column.name(), column.typeName(),
							TypeRef.of(column.typeOwner(), column.typePackage(), column.typeName())));
				}
				return members(connection, columns, false);
			}
			if ("PL/SQL RECORD".equals(found.get(0)[0])) {
				List<Member> fields = new ArrayList<>();
				for (String[] row : rows(connection, "SELECT ATTR_NAME, ATTR_TYPE_NAME, ATTR_TYPE_OWNER,"
						+ " ATTR_TYPE_PACKAGE, ATTR_TYPE_MOD FROM ALL_PLSQL_TYPE_ATTRS WHERE OWNER = ? AND PACKAGE_NAME = ?"
						+ " AND TYPE_NAME = ? ORDER BY ATTR_NO", type.owner(), type.pkg(), type.name())) {
					if (row[4] != null) {
						return null;
					}
					fields.add(new Member(row[0], row[1], TypeRef.of(row[2], row[3], row[1])));
				}
				return members(connection, fields, false);
			}
			List<String[]> collection = rows(connection, "SELECT ELEM_TYPE_NAME, ELEM_TYPE_OWNER, ELEM_TYPE_PACKAGE,"
					+ " ELEM_TYPE_MOD, INDEX_BY FROM ALL_PLSQL_COLL_TYPES WHERE OWNER = ? AND PACKAGE_NAME = ? AND"
					+ " TYPE_NAME = ?", type.owner(), type.pkg(), type.name());
			if (collection.isEmpty() || collection.get(0)[3] != null) {
				return null;
			}
			String[] row = collection.get(0);
			Member element = new Member(null, row[0], TypeRef.of(row[1], row[2], row[0]));
			if (row[4] != null) {
				// an INDEX BY with its keys (#227), a PLS_INTEGER's or a VARCHAR2's
				return keyed(connection, element, row[4].contains("CHAR"));
			}
			return elements(connection, element);
		}
		List<String[]> found = rows(connection, "SELECT TYPECODE, FINAL, NULL, NULL FROM ALL_TYPES WHERE OWNER = ? AND"
				+ " TYPE_NAME = ?", type.owner(), type.name());
		if (found.isEmpty()) {
			return null;
		}
		if ("COLLECTION".equals(found.get(0)[0])) {
			List<String[]> collection = rows(connection, "SELECT ELEM_TYPE_NAME, ELEM_TYPE_OWNER, ELEM_TYPE_MOD, NULL"
					+ " FROM ALL_COLL_TYPES WHERE OWNER = ? AND TYPE_NAME = ?", type.owner(), type.name());
			if (collection.isEmpty() || collection.get(0)[2] != null) {
				return null;
			}
			String[] row = collection.get(0);
			return elements(connection, new Member(null, row[0], TypeRef.of(row[1], null, row[0])));
		}
		if (!"OBJECT".equals(found.get(0)[0]) || !"YES".equals(found.get(0)[1])) {
			return null;
		}
		List<Member> attributes = new ArrayList<>();
		for (String[] row : rows(connection, "SELECT ATTR_NAME, ATTR_TYPE_NAME, ATTR_TYPE_OWNER, ATTR_TYPE_MOD FROM"
				+ " ALL_TYPE_ATTRS WHERE OWNER = ? AND TYPE_NAME = ? ORDER BY ATTR_NO", type.owner(), type.name())) {
			if (row[3] != null) {
				return null;
			}
			attributes.add(new Member(row[0], row[1], TypeRef.of(row[2], null, row[1])));
		}
		return members(connection, attributes, true);
	}

	/**
	 * The code that writes an object type, {@code nullable}, or a record or a {@code %ROWTYPE}, which cannot be
	 * {@code NULL}, as a JSON object of {@code members}, appended piece by piece to a {@code CLOB} (#343).
	 */
	private Generated members(Connection connection, List<Member> members, boolean nullable) throws SQLException {
		if (members.isEmpty()) {
			return null;
		}
		JsonText.Writer writer = new JsonText.Writer();
		StringBuilder code = new StringBuilder("    l_json CLOB;\n  BEGIN\n");
		if (nullable) {
			code.append("    IF p_value IS NULL THEN\n      RETURN NULL;\n    END IF;\n");
		}
		code.append("    SYS.DBMS_LOB.CREATETEMPORARY(l_json, TRUE);\n");
		for (int i = 0; i < members.size(); i++) {
			Member member = members.get(i);
			String value = writing(connection, member, "p_value." + PlsqlLiterals.quoted(List.of(member.name())), writer);
			if (value == null) {
				return null;
			}
			code.append("    SYS.DBMS_LOB.APPEND(l_json, ")
					.append(PlsqlLiterals.of((i == 0 ? "{" : ",") + JsonText.key(member.name()) + ":")).append(" || ")
					.append(value).append(");\n");
		}
		return new Generated(code.append("    SYS.DBMS_LOB.APPEND(l_json, '}');\n    RETURN l_json;\n").toString(),
				nullable, writer.declarations());
	}

	/** The code that writes a nested table or a VARRAY of {@code element} as a JSON array, in order of the index. */
	private Generated elements(Connection connection, Member element) throws SQLException {
		JsonText.Writer writer = new JsonText.Writer();
		String value = writing(connection, element, "p_value(l_index)", writer);
		if (value == null) {
			return null;
		}
		String code = "    l_json  CLOB;\n    l_index PLS_INTEGER;\n  BEGIN\n"
				+ "    IF p_value IS NULL THEN\n      RETURN NULL;\n    END IF;\n"
				+ "    SYS.DBMS_LOB.CREATETEMPORARY(l_json, TRUE);\n    SYS.DBMS_LOB.APPEND(l_json, '[');\n"
				+ "    l_index := p_value.FIRST;\n    WHILE l_index IS NOT NULL LOOP\n"
				+ "      SYS.DBMS_LOB.APPEND(l_json, CASE WHEN l_index <> p_value.FIRST THEN ',' END || " + value + ");\n"
				+ "      l_index := p_value.NEXT(l_index);\n    END LOOP;\n"
				+ "    SYS.DBMS_LOB.APPEND(l_json, ']');\n    RETURN l_json;\n";
		return new Generated(code, true, writer.declarations());
	}

	/**
	 * An {@code INDEX BY PLS_INTEGER}'s elements by their keys, in their order, as a JSON object (#227): {@code {"-5":9,
	 * "7":3}}, an empty one {@code {}}. It is never {@code NULL} in PL/SQL. A {@code List} sent is at keys from 1, and
	 * written so.
	 */
	private Generated keyed(Connection connection, Member element, boolean byText) throws SQLException {
		JsonText.Writer writer = new JsonText.Writer();
		String value = writing(connection, element, "p_value(l_index)", writer);
		// a text's key as a JSON string, escaped, as a VARCHAR2's value is (#227, phase 3a)
		String key = byText ? written("VARCHAR2", "l_index", writer) : "'\"' || l_index || '\"'";
		if (value == null || key == null) {
			return null;
		}
		String code = "    l_json  CLOB;\n    l_index " + (byText ? "VARCHAR2(32767)" : "PLS_INTEGER") + ";\n  BEGIN\n"
				+ "    SYS.DBMS_LOB.CREATETEMPORARY(l_json, TRUE);\n    SYS.DBMS_LOB.APPEND(l_json, '{');\n"
				+ "    l_index := p_value.FIRST;\n    WHILE l_index IS NOT NULL LOOP\n"
				+ "      SYS.DBMS_LOB.APPEND(l_json, CASE WHEN l_index <> p_value.FIRST THEN ',' END || " + key + " || ':' || "
				+ value + ");\n"
				+ "      l_index := p_value.NEXT(l_index);\n    END LOOP;\n"
				+ "    SYS.DBMS_LOB.APPEND(l_json, '}');\n    RETURN l_json;\n";
		return new Generated(code, true, writer.declarations());
	}

	/**
	 * The PL/SQL expression that writes {@code value}, of {@code member}'s type, as JSON, {@code null} for SQL
	 * {@code NULL}; or {@code null} for a type the mocks do not write.
	 */
	private String writing(Connection connection, Member member, String value, JsonText.Writer writer)
			throws SQLException {
		if (member.type() == null) {
			return written(scalar(member.scalar()), value, writer);
		}
		Serializer nested = serializerOf(connection, member.type());
		return nested == null ? null : "NVL(" + nested.function() + "(" + value + "), 'null')";
	}

	/**
	 * A scalar type as {@link #written} names it: a column's type has its precisions, {@code TIMESTAMP(6) WITH TIME
	 * ZONE}, which an attribute's does not, {@code TIMESTAMP WITH TZ}; and the dictionary names a {@code BOOLEAN}
	 * {@code PL/SQL BOOLEAN} before 23ai, in a RECORD's field and a package collection's element.
	 */
	private static String scalar(String type) {
		String bare = type.replaceAll("\\(\\d+\\)", "");
		return switch (bare) {
			case "TIMESTAMP WITH TIME ZONE" -> "TIMESTAMP WITH TZ";
			case "TIMESTAMP WITH LOCAL TIME ZONE" -> "TIMESTAMP WITH LOCAL TZ";
			case "PLS_INTEGER", "BINARY_INTEGER", "SIMPLE_INTEGER", "NATURAL", "NATURALN", "POSITIVE", "POSITIVEN",
					"SIGNTYPE" -> "INTEGER";
			// a RECORD's field and a package collection's element before 23ai (#649)
			case "PL/SQL BOOLEAN" -> "BOOLEAN";
			default -> bare;
		};
	}

	/** The rows of {@code sql}, of four columns at least, with {@code binds} bound in order. */
	private static List<String[]> rows(Connection connection, String sql, String... binds) throws SQLException {
		List<String[]> rows = new ArrayList<>();
		try (PreparedStatement select = connection.prepareStatement(sql)) {
			for (int i = 0; i < binds.length; i++) {
				select.setString(i + 1, binds[i]);
			}
			try (ResultSet found = select.executeQuery()) {
				int columns = found.getMetaData().getColumnCount();
				while (found.next()) {
					String[] row = new String[columns];
					for (int i = 0; i < columns; i++) {
						row[i] = found.getString(i + 1);
					}
					rows.add(row);
				}
			}
		}
		return rows;
	}

	/**
	 * The key a serializer writes a national text under, as {@code {"$nchar": hexadecimal}}: its hexadecimal is told
	 * from a text's, and a failed verify shows it as text (see {@link #shown}). An object type with a single attribute
	 * named {@code "$nchar"}, in quotes, would be shown so too; written as JSON, it would compare as it should.
	 */
	static final String NATIONAL = "$nchar";

	/** The characters, or bytes, of a LOB, a RAW or a national text written as hexadecimal at once. */
	private static final int HEX_PIECE = 8_000;

	/**
	 * Functions of each serializer's body, which write a national text as the hexadecimal digits of its
	 * {@code AL16UTF16} bytes, as a call records a scalar one (#215), in pieces, into a CLOB: a long national text would
	 * not fit in a {@code VARCHAR2}, and one taken into the database's character set would lose what it cannot hold.
	 */
	private static final String HEX_FUNCTIONS = String.format(Locale.ROOT, """
			  FUNCTION hex_of_nclob(p_value NCLOB) RETURN CLOB IS
			    l_hex CLOB;
			  BEGIN
			    SYS.DBMS_LOB.CREATETEMPORARY(l_hex, TRUE);
			    FOR l_piece IN 0 .. CEIL(SYS.DBMS_LOB.GETLENGTH(p_value) / %1$d) - 1 LOOP
			      SYS.DBMS_LOB.APPEND(l_hex, TO_CLOB(RAWTOHEX(SYS.UTL_I18N.STRING_TO_RAW(
			        SYS.DBMS_LOB.SUBSTR(p_value, %1$d, l_piece * %1$d + 1), 'AL16UTF16'))));
			    END LOOP;
			    RETURN l_hex;
			  END hex_of_nclob;

			  FUNCTION national(p_hex CLOB) RETURN CLOB IS
			  BEGIN
			    RETURN '{"%2$s":"' || p_hex || '"}';
			  END national;

			  FUNCTION hex_of_text(p_value NVARCHAR2) RETURN CLOB IS
			    l_hex CLOB;
			  BEGIN
			    SYS.DBMS_LOB.CREATETEMPORARY(l_hex, TRUE);
			    FOR l_piece IN 0 .. CEIL(LENGTH(p_value) / %1$d) - 1 LOOP
			      SYS.DBMS_LOB.APPEND(l_hex, TO_CLOB(RAWTOHEX(SYS.UTL_I18N.STRING_TO_RAW(
			        SUBSTR(p_value, l_piece * %1$d + 1, %1$d), 'AL16UTF16'))));
			    END LOOP;
			    RETURN l_hex;
			  END hex_of_text;
			""", HEX_PIECE, NATIONAL);

	/**
	 * The PL/SQL expression a serializer writes {@code value}, of the scalar type {@code type}, with, {@code null} for
	 * SQL {@code NULL}; or {@code null} for a type it does not write so far. Two values the database holds as equal are
	 * written as the same text: a number as a number, so its scale in Java does not count; a date, a timestamp and an
	 * interval by fixed formats, to the fraction the type keeps, a year BC with its sign; a time zone as the instant in
	 * UTC, as {@code =} compares it; a {@code BINARY_DOUBLE} and a {@code BINARY_FLOAT} as a number, as a string of
	 * its digits beyond the range of a {@code NUMBER}, or as {@code "NaN"}, {@code "Infinity"} or {@code "-Infinity"};
	 * bytes as hexadecimal, and national text as that of its
	 * bytes, under {@link #NATIONAL} (see {@link #HEX_FUNCTIONS}). Written by the library, not by
	 * {@code JSON_OBJECT_T}, whose {@code put} of a {@code CLOB} over 32,767 characters fails before 19c (#343).
	 */
	private static String written(String type, String value, JsonText.Writer writer) {
		String instant = "'SYYYY-MM-DD\"T\"HH24:MI:SS.FF9\"Z\"'";
		return switch (type) {
			case "NUMBER", "INTEGER", "FLOAT" -> writer.number(value);
			case "VARCHAR2", "CHAR", "CLOB" -> writer.quoted(value);
			case "BOOLEAN" -> "CASE WHEN " + value + " THEN 'true' WHEN NOT " + value + " THEN 'false' ELSE 'null' END";
			case "DATE" -> JsonText.plain("LTRIM(TO_CHAR(" + value + ", 'SYYYY-MM-DD\"T\"HH24:MI:SS'))");
			case "TIMESTAMP" -> JsonText.plain("LTRIM(TO_CHAR(" + value + ", 'SYYYY-MM-DD\"T\"HH24:MI:SS.FF9'))");
			case "TIMESTAMP WITH TZ" -> JsonText.plain("LTRIM(TO_CHAR(SYS_EXTRACT_UTC(" + value + "), " + instant + "))");
			case "TIMESTAMP WITH LOCAL TZ" -> JsonText.plain("LTRIM(TO_CHAR(SYS_EXTRACT_UTC(CAST(" + value
					+ " AS TIMESTAMP WITH TIME ZONE)), " + instant + "))");
			case "INTERVAL DAY TO SECOND", "INTERVAL YEAR TO MONTH" -> JsonText.plain("TO_CHAR(" + value + ")");
			case "BINARY_DOUBLE", "BINARY_FLOAT" -> "CASE WHEN " + value + " IS NULL THEN 'null' WHEN " + value
					+ " IS NAN THEN '\"NaN\"' WHEN " + value + " IS INFINITE THEN CASE WHEN " + value
					+ " > 0 THEN '\"Infinity\"' ELSE '\"-Infinity\"' END"
					// beyond NUMBER's range, which a CAST would overflow or turn into 0, and JSON's parser, which
					// reads a number as a NUMBER, as well: its own digits, as a string (#357)
					+ " WHEN ABS(" + value + ") >= 1E126D OR (" + value + " <> 0 AND ABS(" + value + ") < 1E-130D)"
					+ " THEN '\"' || " + writer.scalar("BINARY_DOUBLE", value) + " || '\"' ELSE "
					+ writer.number("CAST(" + value + " AS NUMBER)") + " END";
			case "RAW", "BLOB" -> writer.bytes(type, value);
			case "NVARCHAR2", "NCHAR" -> "CASE WHEN " + value + " IS NULL THEN TO_CLOB('null')"
					+ " ELSE national(hex_of_text(" + value + ")) END";
			case "NCLOB" -> "CASE WHEN " + value + " IS NULL THEN TO_CLOB('null')"
					+ " ELSE national(hex_of_nclob(" + value + ")) END";
			default -> null;
		};
	}

	/**
	 * What a comparison by value of the {@code index}-th Java parameter leaves out, as {@link Matcher.EqualIgnoring}
	 * holds it, with the function that removes it compiled: the attributes the classes of {@code value} ignore, and
	 * those {@code fields} map; or {@code null} when there is nothing to leave out. A field there is not is refused.
	 */
	private String leftOut(RoutineMetadata routine, RoutineInvocationHandler handler, Method method, int index,
			List<String> fields, Object value, Connection connection) throws SQLException {
		List<List<String>> paths;
		try {
			paths = handler.leftOut(method, index, fields, connection);
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException(routine.qualifiedName() + ": "
					+ new Matcher.EqualIgnoring(value, fields) + " for "
					+ argumentOf(routine, method, method.getParameters(), index).name() + ": " + e.getMessage(), e);
		}
		if (paths.isEmpty()) {
			return null;
		}
		synchronized (serializers) {
			if (stripper == null) {
				stripper = compiledStripper(connection);
			}
		}
		return JsonCodec.text(paths);
	}

	/**
	 * Compiles, in the test's edition, the function that removes paths from a composite written as JSON: each path a
	 * JSON array of attribute names, {@code "*"} for each element of an array, given in a JSON array. A path that
	 * reaches no member, through a {@code null} or a missing one, removes nothing. Generic, as it works on the JSON,
	 * not on the type; with {@code JSON_OBJECT_T} and {@code JSON_ARRAY_T}, from 12.2 on, as {@code JSON_TRANSFORM}
	 * is from 21c only, and {@code JSON_MERGEPATCH} does not reach into arrays. Read from the JSON's AL32UTF8 bytes,
	 * and given as them, as 12.2 does not parse a character beyond ASCII from a {@code CLOB} when the database's
	 * character set is not Unicode, and from 19c on the guide warns of a lossy conversion to such a set (#345; see
	 * {@link JsonDocuments}). Parsed, a number becomes Oracle's {@code NUMBER}: beyond it, as a large
	 * {@code BINARY_DOUBLE}, it is written otherwise.
	 */
	private String compiledStripper(Connection connection) throws SQLException {
		String pkg = "PENITENT_JSON_" + edition.substring(PREFIX.length()) + "_STRIP";
		String spec = "CREATE OR REPLACE PACKAGE \"" + schema + "\"." + pkg + " AS\n"
				+ "  FUNCTION STRIPPED(p_json CLOB, p_paths VARCHAR2) RETURN BLOB;\nEND " + pkg + ";";
		String body = "CREATE OR REPLACE PACKAGE BODY \"" + schema + "\"." + pkg + " AS\n" + STRIPPER + "END " + pkg
				+ ";";
		for (String[] unit : new String[][] { { spec, "PACKAGE" }, { body, "PACKAGE BODY" } }) {
			List<String> errors = compileInEdition(connection, unit[0], schema, pkg, unit[1]);
			if (!errors.isEmpty()) {
				throw new IllegalStateException("the function that removes paths from JSON does not compile in the"
						+ " test's edition:\n  " + String.join("\n  ", errors) + "\n" + unit[0]);
			}
		}
		MockLog.generated(spec + "\n" + body);
		return "\"" + schema + "\"." + pkg + ".STRIPPED";
	}

	/** The body of {@link #compiledStripper}'s function. */
	private static final String STRIPPER = JsonDocuments.UTF8 + """
			  PROCEDURE strip(p_element JSON_ELEMENT_T, p_path JSON_ARRAY_T, p_from PLS_INTEGER) IS
			    l_object JSON_OBJECT_T;
			    l_array  JSON_ARRAY_T;
			    l_key    VARCHAR2(32767);
			  BEGIN
			    IF p_element IS NULL OR p_from >= p_path.get_size THEN
			      RETURN;
			    END IF;
			    l_key := p_path.get_string(p_from);
			    IF l_key = '*' THEN
			      IF p_element.is_array THEN
			        l_array := TREAT(p_element AS JSON_ARRAY_T);
			        FOR l_index IN 0 .. l_array.get_size - 1 LOOP
			          strip(l_array.get(l_index), p_path, p_from + 1);
			        END LOOP;
			      END IF;
			    ELSIF p_element.is_object THEN
			      l_object := TREAT(p_element AS JSON_OBJECT_T);
			      IF p_from = p_path.get_size - 1 THEN
			        l_object.remove(l_key);
			      ELSE
			        strip(l_object.get(l_key), p_path, p_from + 1);
			      END IF;
			    END IF;
			  END strip;

			  FUNCTION STRIPPED(p_json CLOB, p_paths VARCHAR2) RETURN BLOB IS
			    l_json  JSON_ELEMENT_T;
			    l_paths JSON_ARRAY_T := JSON_ARRAY_T.parse(l_penitent_utf8(p_paths));
			  BEGIN
			    IF p_json IS NULL THEN
			      RETURN NULL;
			    END IF;
			    l_json := JSON_ELEMENT_T.parse(l_penitent_utf8(p_json));
			    FOR l_index IN 0 .. l_paths.get_size - 1 LOOP
			      strip(l_json, TREAT(l_paths.get(l_index) AS JSON_ARRAY_T), 0);
			    END LOOP;
			    RETURN l_json.to_blob;
			  END STRIPPED;
			""";

	/**
	 * {@code literal}, a value written as PL/SQL, written as JSON by {@code serializer}, in the test's edition, the
	 * paths {@code leftOut} names removed, when there are.
	 */
	private String serialized(Connection connection, String serializer, PlsqlLiterals.Written literal, String leftOut)
			throws SQLException {
		String written = serializer + "(" + literal + ")";
		return inEdition(connection, leftOut == null ? "BEGIN ? := " + written + "; END;"
				: "BEGIN ? := " + stripper + "(" + written + ", " + PlsqlLiterals.of(leftOut) + "); END;", null,
				leftOut != null);
	}

	/** {@code json}, a composite written as JSON, the paths {@code leftOut} names removed, as a stub removes them. */
	private String stripped(Connection connection, String json, String leftOut) throws SQLException {
		return inEdition(connection, "BEGIN ? := " + stripper + "(?, " + PlsqlLiterals.of(leftOut) + "); END;", json,
				true);
	}

	/**
	 * What {@code block} gives in its first placeholder, run in the test's edition, {@code argument}, when not
	 * {@code null}, bound to the second: the text of a {@code CLOB}, or of a {@code BLOB}'s AL32UTF8 bytes, as the
	 * function that removes paths gives them.
	 */
	private String inEdition(Connection connection, String block, String argument, boolean bytes) throws SQLException {
		try {
			EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + edition);
			try (java.sql.CallableStatement call = connection.prepareCall(block)) {
				call.registerOutParameter(1, bytes ? java.sql.Types.BLOB : java.sql.Types.CLOB);
				if (argument != null) {
					call.setClob(2, new java.io.StringReader(argument), argument.length());
				}
				call.execute();
				if (!bytes) {
					return call.getString(1);
				}
				java.sql.Blob blob = call.getBlob(1);
				return blob == null ? null : new String(blob.getBytes(1, Math.toIntExact(blob.length())),
						java.nio.charset.StandardCharsets.UTF_8);
			}
		} finally {
			EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + defaultEdition);
		}
	}

	/**
	 * Only a stubbed routine records its calls: one that is not runs its real code, which records nothing, so a
	 * count of its calls would always be zero, and a {@code never()} would pass whatever happened.
	 */
	private void requireStubbed(RoutineMetadata routine) {
		String key = BodyRewriter.callKey(routine);
		boolean stubbed = stubsByPackage.getOrDefault(packageOf(routine), List.of()).stream()
				.anyMatch(stub -> BodyRewriter.callKey(routineOf(stub.invocation())).equals(key));
		if (!stubbed) {
			throw new IllegalStateException(routine.qualifiedName() + " has no stub in this test, so its calls are not"
					+ " recorded: only a stubbed routine records them, and verify can only count those");
		}
	}

	/** A value a verification binds: as text, which a CLOB is compared with, or as the driver binds it. */
	private record Expected(Object value, boolean text, String dataType) {

		void bind(PreparedStatement statement, int position) throws SQLException {
			if (text) {
				String string = (String) value;
				statement.setClob(position, new java.io.StringReader(string), string.length());
			} else if (value instanceof Double number && dataType.equals("BINARY_DOUBLE")) {
				statement.unwrap(oracle.jdbc.OraclePreparedStatement.class).setBinaryDouble(position, number);
			} else if (value instanceof Float number && dataType.equals("BINARY_FLOAT")) {
				statement.unwrap(oracle.jdbc.OraclePreparedStatement.class).setBinaryFloat(position, number);
			} else {
				// built as the core builds a parameter, from its fields: drivers 19 and 21 took a LocalDate or a
				// LocalDateTime through the JVM's zone, so that a day or a time it skips did not match (#204)
				statement.setObject(position, io.github.rponte.penitent.internal.convert.ScalarCodec.forDriver(value,
						dataType));
			}
		}
	}

	/**
	 * The value a recorded argument is compared with: a BOOLEAN is recorded as 'true' or 'false', since only Oracle
	 * 23ai takes a BOOLEAN into SQL; bytes, of a RAW or a BLOB, as their hex digits, as JSON_ARRAY writes them; and a
	 * text, of any length, as itself.
	 */
	private static Expected expected(RoutineMetadata.Argument parameter, Object encoded) throws SQLException {
		if (parameter.isBoolean()) {
			return new Expected(Boolean.TRUE.equals(encoded) ? "true" : "false", true, parameter.dataType());
		}
		Object value = encoded;
		if (value instanceof java.sql.Clob clob) {
			value = clob.getSubString(1, Math.toIntExact(clob.length()));
		} else if (value instanceof java.sql.Blob blob) {
			value = blob.getBytes(1, Math.toIntExact(blob.length()));
		}
		if (value instanceof byte[] bytes) {
			value = java.util.HexFormat.of().withUpperCase().formatHex(bytes);
		}
		if (value instanceof String national && BodyRewriter.national(parameter)) {
			// recorded as the hexadecimal of its AL16UTF16 bytes (see BodyRewriter), which UTF-16BE writes
			value = java.util.HexFormat.of().withUpperCase()
					.formatHex(national.getBytes(java.nio.charset.StandardCharsets.UTF_16BE));
		}
		boolean text = recorded(parameter, 0) == null;
		return new Expected(text ? String.valueOf(value) : value, text, parameter.dataType());
	}

	/**
	 * The SQL expression of a recorded argument read back as its type, from the text the mocked body wrote (see
	 * {@link JsonText}), with the formats it wrote it in, so that it is compared as the database holds it (#348): a
	 * number by {@code RETURNING NUMBER}; a date, a timestamp and a time zone by {@code TO_DATE},
	 * {@code TO_TIMESTAMP} and {@code TO_TIMESTAMP_TZ}, a year BC included, an offset of zero written {@code Z}; a
	 * {@code TIMESTAMP WITH LOCAL TIME ZONE} as one with a time zone, as it was written; an interval by
	 * {@code TO_DSINTERVAL} and {@code TO_YMINTERVAL}, which read ISO 8601; a {@code BINARY_DOUBLE} or a
	 * {@code BINARY_FLOAT} by {@code TO_BINARY_DOUBLE}, which reads {@code Nan} and {@code Inf}, its point the
	 * session's. {@code JSON_VALUE} without {@code RETURNING} gives the text, on every version, where
	 * {@code RETURNING} lacks a type before 19c, and gave a negative offset positive on 12.2. {@code null} for text,
	 * bytes and booleans, which the recording keeps as text, compared in Java (see {@link #matching}).
	 */
	private static String recorded(RoutineMetadata.Argument parameter, int index) {
		String text = "JSON_VALUE(ARGS, '$[" + index + "]')";
		String type = parameter.dataType();
		if (type.equals("DATE")) {
			return "TO_DATE(" + text + ", 'SYYYY-MM-DD\"T\"HH24:MI:SS')";
		}
		if (type.startsWith("TIMESTAMP")) {
			return type.contains("TIME ZONE")
					? "TO_TIMESTAMP_TZ(REPLACE(" + text + ", 'Z', '+00:00'), 'SYYYY-MM-DD\"T\"HH24:MI:SS.FFTZH:TZM')"
					: "TO_TIMESTAMP(" + text + ", 'SYYYY-MM-DD\"T\"HH24:MI:SS.FF')";
		}
		if (type.startsWith("INTERVAL DAY")) {
			return "TO_DSINTERVAL(" + text + ")";
		}
		if (type.startsWith("INTERVAL YEAR")) {
			return "TO_YMINTERVAL(" + text + ")";
		}
		if (type.equals("BINARY_DOUBLE") || type.equals("BINARY_FLOAT")) {
			return "TO_" + type + "(REPLACE(" + text + ", '.', TO_CHAR(0, 'FMD')))";
		}
		if (parameter.isNumeric()) {
			return "JSON_VALUE(ARGS, '$[" + index + "]' RETURNING NUMBER)";
		}
		return null;
	}

	/**
	 * {@code recorded}, a recorded argument read back as its type (see {@link #recorded}), converted only on the calls
	 * of the routine verified, in the test's edition (#472). The table holds the calls of every routine of the test,
	 * each argument as its own type wrote it, and Oracle promises no order for the conditions of a {@code WHERE}: by
	 * the table's statistics, the optimizer may put the conversion before {@code ROUTINE = ?}, and then convert
	 * another routine's argument, as {@code TO_DATE} of a number's {@code 24.9}, which raises {@code ORA-01840}. A
	 * searched {@code CASE} never evaluates the expression of a condition that is not true, as Oracle documents its
	 * short-circuit evaluation: on another routine's call the expression is {@code NULL}, and the call is left out by
	 * the query's own {@code ROUTINE = ?}, even for {@code IS NULL}; a conversion that fails on the routine's own call
	 * still raises. Its two binds, the edition and the routine's key, are added by {@link #guard}, in the same place.
	 */
	private static String guarded(String recorded) {
		return "CASE WHEN EDITION_NAME = ? AND ROUTINE = ? THEN " + recorded + " END";
	}

	/** Binds the edition and the routine's key of a {@link #guarded} expression, in its place among {@code binds}. */
	private void guard(List<Bind> binds, String key) {
		binds.add((statement, position) -> statement.setString(position, edition));
		binds.add((statement, position) -> statement.setString(position, key));
	}

	/** A value bound to a verification's query at its position. */
	@FunctionalInterface
	private interface Bind {
		void bind(PreparedStatement statement, int position) throws SQLException;
	}

	/** What an argument compared in Java takes, given the text the recording holds at its index. */
	@FunctionalInterface
	private interface Check {
		boolean matches(String element) throws SQLException;
	}

	/**
	 * How many of the recorded calls {@code rows} holds take, at each index of {@code checks}, what the check asks.
	 * Each argument as the recording holds it, read whole in Java: a text compared as {@code DBMS_LOB.COMPARE}
	 * compares, character by character, of any length. On 12.2, SQL does not give it: {@code JSON_VALUE} returns
	 * {@code VARCHAR2(4000)} at most, and {@code NULL} beyond it, its default {@code NULL ON ERROR} hiding
	 * {@code ORA-40478}; a {@code CLOB} column of {@code JSON_TABLE} is {@code ORA-40484}, though 12.2's guide lists it;
	 * measured on 12.2.0.1. PL/SQL's {@code JSON_ARRAY_T.get_Clob} reads it, but gives it in the database's character
	 * set, which may not hold it; Java reads the recording already, and compares without a conversion.
	 */
	private static int matching(ResultSet rows, Map<Integer, Check> checks) throws SQLException {
		int count = 0;
		calls: while (rows.next()) {
			List<String> elements = elements(rows.getString(1));
			for (Map.Entry<Integer, Check> check : checks.entrySet()) {
				if (!check.getValue().matches(elements.get(check.getKey()))) {
					continue calls;
				}
			}
			count++;
		}
		return count;
	}

	/**
	 * The elements of a JSON array, each as its text, as the mocked body wrote them: told apart by the brackets and the
	 * quotes, not parsed, so that a number beyond Oracle's {@code NUMBER}, a {@code BINARY_DOUBLE}'s, which the driver's
	 * parser refuses, does not fail the reading of the others.
	 */
	static List<String> elements(String array) {
		List<String> elements = new ArrayList<>();
		int depth = 0;
		int start = 0;
		boolean quoted = false;
		for (int i = 0; i < array.length(); i++) {
			char c = array.charAt(i);
			if (quoted) {
				if (c == '\\') {
					i++;
				} else if (c == '"') {
					quoted = false;
				}
			} else if (c == '"') {
				quoted = true;
			} else if (c == '[' || c == '{') {
				if (depth++ == 0) {
					start = i + 1;
				}
			} else if (c == ']' || c == '}') {
				if (--depth == 0) {
					String last = array.substring(start, i).trim();
					if (!last.isEmpty() || !elements.isEmpty()) {
						elements.add(last);
					}
				}
			} else if (c == ',' && depth == 1) {
				elements.add(array.substring(start, i).trim());
				start = i + 1;
			}
		}
		return elements;
	}

	/** A recorded text, from its JSON string, or {@code null} for the JSON {@code null}, SQL {@code NULL}. */
	private static String textOf(String element) {
		Object value = JsonCodec.document(element);
		return value == null ? null : value.toString();
	}

	/**
	 * A recorded composite's JSON, as its writer wrote it, from the object it is recorded in (see
	 * {@link BodyRewriter#recordedComposite}), or {@code null} for SQL {@code NULL}, recorded as {@code {}}.
	 */
	private static String compositeOf(String element) {
		String prefix = "{\"v\":";
		return element.startsWith(prefix) && element.endsWith("}")
				? element.substring(prefix.length(), element.length() - 1) : null;
	}

	/**
	 * Whether {@code cameIn}, a recorded text, is the document {@code expected} is, told as a stub tells it (see
	 * {@link JsonDocuments}), so that both agree, lax syntax included; SQL {@code NULL} is none.
	 */
	private boolean sameDocument(Connection connection, String cameIn, String expected) throws SQLException {
		if (cameIn == null) {
			return false;
		}
		try (java.sql.CallableStatement call = connection.prepareCall("DECLARE\n" + sameDocument
				+ "BEGIN\n  ? := CASE WHEN l_penitent_same_document(?, ?) THEN 1 ELSE 0 END;\nEND;")) {
			call.registerOutParameter(1, java.sql.Types.INTEGER);
			call.setClob(2, new java.io.StringReader(cameIn), cameIn.length());
			call.setClob(3, new java.io.StringReader(expected), expected.length());
			call.execute();
			return call.getInt(1) == 1;
		}
	}

	/** The index of the Java parameter each Oracle parameter of {@code routine} binds, by its name. */
	private static Map<String, Integer> javaIndexes(RoutineMetadata routine, Invocation invocation) {
		Map<String, Integer> indexes = new HashMap<>();
		for (int i = 0; i < invocation.method().getParameterCount(); i++) {
			indexes.put(routine.parameters().get(i).name(), i);
		}
		return indexes;
	}

	private static String timesOf(int count) {
		return count == 1 ? "1 time" : count + " times";
	}

	// ---------------------------------------------------------------- routines

	private RoutineMetadata routineOf(Invocation invocation) {
		Object describer = describerOf(invocation.mock());
		try {
			RoutineMetadata routine = Views.handlerOf(describer).describe(invocation.method());
			if (routine.packageName() != null) {
				namers.add(new Dictionary.ObjectName(routine.schema(), routine.packageName()));
			}
			return routine;
		} catch (RuntimeException e) {
			if (noConnectionToSpare(e)) {
				throw noConnection(e);
			}
			throw e;
		}
	}

	/**
	 * A connection of the mocks' own, outside any transaction of the test: DDL commits. The pool has to have one to
	 * spare besides those the test holds, or the mocks wait for one until the pool gives up.
	 */
	private Connection connection() throws SQLException {
		try {
			return base.getConnection();
		} catch (SQLException e) {
			if (noConnectionToSpare(e)) {
				throw noConnection(e);
			}
			throw e;
		}
	}

	private static boolean noConnectionToSpare(Throwable failure) {
		for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
			if (cause instanceof java.sql.SQLTransientConnectionException) {
				return true;
			}
		}
		return false;
	}

	private static IllegalStateException noConnection(Throwable cause) {
		return new IllegalStateException("the mocks need a connection of their own, besides those the test holds, and"
				+ " the pool had none to spare: give the pool at least one connection more than the test uses at once",
				cause);
	}

	private Object describerOf(MockHandler mock) {
		return describers.computeIfAbsent(new Described(mock.type(), mock.settings()),
				described -> PlsqlPackages.create(described.type(), base, described.settings()));
	}

	/**
	 * {@code invocation}, with each {@link PlsqlOut} argument matched by its parameter's mode (#150). An {@code IN OUT}
	 * matches the value that came in, as an {@code IN} parameter does: a {@code PlsqlOut} given as it is by the value
	 * it holds, {@code null} matching SQL {@code NULL}, and {@code inOut(cameIn, goesOut)} by {@code cameIn}, in a stub.
	 * The calls are recorded as they come in, before a stub sets anything, so {@code verify} compares the value that
	 * came in, whatever the {@code PlsqlOut} holds afterwards. A pure {@code OUT} has nothing coming in: a
	 * {@code PlsqlOut} with a value, or {@code inOut}, is refused there, as {@code inOut} and {@code out} are in
	 * {@code verify}, which matches what came in only, and {@code inOut} on an {@code IN} parameter, which nothing goes
	 * out through. {@code isNull()} and a plain {@code null} are not a {@code PlsqlOut}, and match SQL {@code NULL}
	 * coming in as they do for an {@code IN} parameter.
	 */
	static Invocation resolved(RoutineMetadata routine, Invocation invocation, boolean verifying) {
		Method method = invocation.method();
		Parameter[] javaParameters = method.getParameters();
		List<Matcher> matchers = new ArrayList<>(invocation.matchers());
		for (int i = 0; i < javaParameters.length; i++) {
			Matcher matcher = matchers.get(i);
			if (!(matcher instanceof Matcher.CameIn || matcher instanceof Matcher.InOut
					|| matcher instanceof Matcher.Out)) {
				continue;
			}
			RoutineMetadata.Argument parameter = argumentOf(routine, method, javaParameters, i);
			String where = routine.qualifiedName() + ": " + parameter.name();
			if (matcher instanceof Matcher.Out) {
				// out(value) sets a stub's value, which verify would not check: it counted as any(). On an IN
				// parameter it does not compile, a PlsqlOut where the parameter is not
				if (verifying) {
					throw new IllegalStateException(parameter.isIn()
							? routine.qualifiedName() + ": verify matches the value that came in through "
									+ parameter.name() + ", not the one that went out, which the stub set: give it"
									+ " PlsqlOut.of(value), isNull() or any(), not out(value)"
							: routine.qualifiedName() + ": verify matches the values that came in, and "
									+ parameter.name() + " is an OUT parameter, which nothing comes in through: give it"
									+ " new PlsqlOut<>() or any(), not out(value)");
				}
				continue;
			}
			if (matcher instanceof Matcher.InOut) {
				if (verifying) {
					throw new IllegalStateException(routine.qualifiedName() + ": verify matches the value that came in"
							+ " through " + parameter.name() + ", not the one that went out, which the stub set: give it"
							+ " PlsqlOut.of(value), isNull() or any(), not inOut(cameIn, goesOut)");
				}
				if (!parameter.isIn()) {
					throw new IllegalStateException(where + " is an OUT parameter, which nothing comes in through, so"
							+ " inOut(cameIn, goesOut) does not fit it: set it with out(value)");
				}
				if (!parameter.isOut()) {
					throw new IllegalStateException(where + " is an IN parameter, which nothing goes out through, so"
							+ " inOut(cameIn, goesOut) does not fit it: match it by its value");
				}
				continue;
			}
			Object value = ((Matcher.CameIn) matcher).value();
			if (parameter.isIn()) {
				matchers.set(i, new Matcher.Equal(value));
			} else if (value == null) {
				matchers.set(i, new Matcher.Any());
			} else {
				throw new IllegalStateException(where + " is an OUT parameter, which nothing comes in through, so it"
						+ " matches no value: give it new PlsqlOut<>() or any(), and set it in a stub with out(value)");
			}
		}
		return new Invocation(invocation.mock(), method, List.copyOf(matchers));
	}

	/** Why a stub cannot hand back a cursor's rows, and what it can do instead, leaving it NULL {@code with}. */
	private static String cursorNotWritten(String with) {
		return "which a stub cannot write yet (https://github.com/rponte/penitent/issues/63): leave it NULL, read as an"
				+ " empty list, with " + with + ", raise an error, or let the routine run over rows the test inserts";
	}

	/**
	 * A cursor, returned or set as an {@code OUT}, has no PL/SQL value a stub could write, as an object type or a
	 * collection has (#63): a stub that gives it rows, a list empty or not, is refused here, naming the routine and the
	 * parameter, before anything is compiled (#421). Left {@code NULL}, by {@code thenReturn(null)}, {@code any()} or
	 * an empty {@code PlsqlOut}, it is taken, and the core reads it as an empty list. A cursor that comes in, {@code IN}
	 * or {@code IN OUT}, the core has refused already, as Java never sends one (#358).
	 */
	private static void requireNoCursorWritten(RoutineMetadata routine, Stub stub) {
		if (stub.action() instanceof Stub.Return returned && returned.function() && returned.value() != null
				&& routine.returnValue().filter(RoutineMetadata.Argument::isCursor).isPresent()) {
			throw new IllegalStateException(routine.qualifiedName() + " returns a cursor, "
					+ cursorNotWritten("thenReturn(null)"));
		}
		Method method = stub.invocation().method();
		Parameter[] javaParameters = method.getParameters();
		List<Matcher> matchers = stub.invocation().matchers();
		for (int i = 0; i < matchers.size(); i++) {
			if (matchers.get(i) instanceof Matcher.Out out && out.value() != null) {
				RoutineMetadata.Argument parameter = argumentOf(routine, method, javaParameters, i);
				if (parameter.isCursor()) {
					throw new IllegalStateException(routine.qualifiedName() + ": " + parameter.name()
							+ " is an OUT cursor, " + cursorNotWritten("any() or new PlsqlOut<>()"));
				}
			}
		}
	}

	/** The parameter of the routine that the Java parameter {@code index} binds, by name or by position. */
	private static RoutineMetadata.Argument argumentOf(RoutineMetadata routine, Method method,
			Parameter[] javaParameters, int index) {
		if (!routine.byName()) {
			return routine.parameters().get(index);
		}
		String name = RoutineMetadata.oracleNameOf(method, javaParameters[index]);
		return routine.parameters().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
	}

	/** The matcher of each parameter of the routine, by its Oracle name, as the call would bind the arguments. */
	private static Map<String, Matcher> byParameter(RoutineMetadata routine, Invocation invocation) {
		Method method = invocation.method();
		Parameter[] javaParameters = method.getParameters();
		List<RoutineMetadata.Argument> parameters = routine.parameters();
		Map<String, Matcher> byParameter = new HashMap<>();
		for (int i = 0; i < javaParameters.length; i++) {
			String name = routine.byName() ? RoutineMetadata.oracleNameOf(method, javaParameters[i])
					: parameters.get(i).name();
			byParameter.put(name, invocation.matchers().get(i));
		}
		return byParameter;
	}

	/**
	 * The unit the stub rewrites, as {@code SCHEMA.NAME}: the package of a routine of a package, or the routine
	 * itself, when it is standalone.
	 */
	private static String packageOf(RoutineMetadata routine) {
		return routine.schema() + "." + unitName(routine);
	}

	private static String unitName(RoutineMetadata routine) {
		return routine.packageName() != null ? routine.packageName() : routine.routineName();
	}

	/** {@code PACKAGE BODY}, or {@code FUNCTION} or {@code PROCEDURE} for a standalone routine. */
	private static String unitType(RoutineMetadata routine) {
		if (routine.packageName() != null) {
			return "PACKAGE BODY";
		}
		return routine.returnValue().isPresent() ? "FUNCTION" : "PROCEDURE";
	}

	/**
	 * A package of another schema, Oracle's or an application's, is mocked by a copy in the schema of the mocks (#658,
	 * #737), see {@link #copied}, or refused before anything is compiled (#705), with the reason of
	 * {@link #refusalOfAnotherSchemas}. Its body, read from {@code ALL_SOURCE} without its owner, was compiled in the
	 * schema of the mocks, where it did not compile, and the stub was accepted with no effect; compiled under its owner,
	 * it would replace the real body for good where that schema does not edition its packages, and where it does, the
	 * code a stub generates calls the schema of the mocks' own objects, which the owner can neither name nor run.
	 */
	private void requireOwnPackage(RoutineMetadata routine) {
		if (routine.packageName() == null || routine.schema().equals(schema)
				|| copies.containsKey(packageOf(routine)) || underOwner.contains(packageOf(routine))) {
			return;
		}
		String refusal;
		try (Connection connection = connection()) {
			boolean oracle = oracleMaintained(connection, routine.schema());
			String whose = oracle ? "is Oracle's" : "is a package of the schema " + routine.schema();
			refusal = refusalOfAnotherSchemas(routine, connection, oracle, whose);
			if (refusal == null && !underOwner.contains(packageOf(routine))) {
				refusal = copied(routine, connection, whose);
			}
		} catch (SQLException e) {
			throw new IllegalStateException("failed to look at " + packageOf(routine) + ": " + e.getMessage(), e);
		}
		if (refusal != null) {
			throw new IllegalStateException(refusal);
		}
	}

	/** How many of the units that name a package with its owner a refusal names. */
	private static final int UNITS_NAMED = 10;

	/**
	 * Why a stub of {@code routine}'s package, of another schema, is refused (#658, phase 1; #737): the most specific
	 * reason, for what no mock of it could ever reach first; {@code oracle} tells whether it is one of Oracle's, and
	 * {@code whose} says so as a refusal starts. A package of Oracle's, or of another application's schema, is to be
	 * mocked by a package of the schema of the mocks, in the test's edition, named as the synonym the code calls it
	 * through, which PL/SQL resolves a name without its owner to before a public synonym, or pointed to by the private
	 * synonym, replaced there. So a spec that is wrapped, which such a package cannot be declared from; a call that names
	 * the owner, from a unit of the schema or from the interface, which goes past it; and a private synonym of that name
	 * that the schema does not edition, which it would have to replace for good, are refused for what they are. A unit
	 * depending on the package itself, rather than on a synonym, names its owner: the dictionary does not tell whether
	 * in a call or only in a type, so both are refused.
	 */
	private String refusalOfAnotherSchemas(RoutineMetadata routine, Connection connection, boolean oracle,
			String whose) throws SQLException {
		String owner = routine.schema();
		String name = routine.packageName();
		String pkg = packageOf(routine);
		List<String> spec = values(connection, "SELECT TEXT FROM ALL_SOURCE WHERE OWNER = ? AND NAME = ? AND TYPE ="
				+ " 'PACKAGE' AND LINE = 1", owner, name);
		// a wrapped source's first row holds many lines, the first ending in "wrapped"
		if (!spec.isEmpty() && spec.get(0).lines().findFirst().orElse("").toUpperCase(Locale.ROOT)
				.matches(".*\\bWRAPPED\\s*$")) {
			return pkg + " " + whose + ", and its spec is wrapped, so the mocks cannot declare a package like it in "
					+ schema + ". Put a package of " + schema + " in front of it, which the code under test calls, and"
					+ " stub that one";
		}
		List<String> units = values(connection, "SELECT DISTINCT NAME || ' (' || TYPE || ')' FROM USER_DEPENDENCIES"
				+ " WHERE REFERENCED_OWNER = ? AND REFERENCED_NAME = ? AND REFERENCED_TYPE = 'PACKAGE' AND TYPE <>"
				+ " 'SYNONYM' ORDER BY 1", owner, name);
		boolean fromInterface = routine.via() == null;
		if (fromInterface || !units.isEmpty()) {
			StringJoiner who = new StringJoiner(", and ");
			if (fromInterface) {
				who.add("the interface");
			}
			if (!units.isEmpty()) {
				who.add(named(units));
			}
			int namers = (fromInterface ? 1 : 0) + units.size();
			String where = units.isEmpty() ? "" : (units.size() == 1 ? "that unit" : "those units") + ", in calls and"
					+ " types alike, which the dictionary does not tell apart";
			if (!oracle) {
				// another application's schema: its body replaced in the test's edition, under its owner (#742)
				String named = pkg + " " + whose + ", and " + who + (namers == 1 ? " names" : " name")
						+ " it with its owner, " + owner;
				String refusal = refusalUnderOwner(routine, connection, whose, named,
						"Call it through a synonym, without its owner, in "
								+ (fromInterface ? "the interface's @PlsqlPackage, leaving the schema out" : "")
								+ (fromInterface && !units.isEmpty() ? ", and in " : "") + where + ", and stub it again");
				if (refusal == null) {
					underOwner.add(pkg);
				}
				return refusal;
			}
			return pkg + " " + whose + ", and " + who + (namers == 1 ? " names" : " name")
					+ " it with its owner, " + owner + ", so a call there never reaches a mock of it, which is a"
					+ " package of " + schema + " named " + name + " in the test's edition. Name it without its owner,"
					+ " as " + name + (fromInterface ? ", leaving the schema out of the interface's @PlsqlPackage" : "")
					+ (units.isEmpty() ? "" : ", in " + where) + ", and stub it again";
		}
		String called = copyName(routine);
		if (!values(connection, "SELECT 1 FROM USER_SYNONYMS WHERE SYNONYM_NAME = ?", called).isEmpty()
				&& !strings(connection, "SELECT OBJECT_TYPE FROM USER_EDITIONED_TYPES").contains("SYNONYM")) {
			return pkg + " " + whose + ", and " + schema + " has a private synonym " + called + ", which a mock of it"
					+ " would have to replace in the test's edition; " + schema + " does not edition its synonyms, so"
					+ " the synonym would change for every session, for good. On a test database, a DBA can run ALTER"
					+ " USER " + schema + " ENABLE EDITIONS FOR SYNONYM, which cannot be undone and rules out some"
					+ " objects using the schema's synonyms afterwards, or drop the synonym";
		}
		String copy = copyName(routine);
		String mock = "a mock of it, which is a package of " + schema + " named " + copy + " in the test's edition";
		if (routine.via().contains("\".\"")) {
			return pkg + " " + whose + ", and the interface names it through " + routine.via().replace("\"", "")
					+ ", a synonym with its owner, so a call there never reaches " + mock + ". Name it without its"
					+ " owner, as " + copy + ", in the interface's @PlsqlPackage, and stub it again";
		}
		List<String> noneditioned = values(connection, "SELECT d.NAME || ' (' || d.TYPE || ')' FROM USER_DEPENDENCIES d"
				+ " WHERE d.REFERENCED_OWNER = 'PUBLIC' AND d.REFERENCED_NAME = ? AND d.REFERENCED_TYPE = 'SYNONYM'"
				+ " AND d.TYPE <> 'SYNONYM' AND NOT EXISTS (SELECT 1 FROM USER_OBJECTS o WHERE o.OBJECT_NAME = d.NAME"
				+ " AND o.OBJECT_TYPE = d.TYPE AND o.EDITION_NAME IS NOT NULL) ORDER BY 1", copy);
		if (!noneditioned.isEmpty()) {
			boolean one = noneditioned.size() == 1;
			return pkg + " " + whose + ", and " + named(noneditioned) + (one ? " calls" : " call") + " it, but " + schema
					+ " does not edition " + (one ? "that kind" : "those kinds") + " of unit, so a call there never"
					+ " reaches " + mock + " (https://github.com/rponte/penitent/issues/727). Put a package of " + schema
					+ " in front of it, which " + (one ? "that unit calls" : "those units call") + ", and stub that one";
		}
		return null;
	}

	/**
	 * Why the body of {@code routine}'s package, of another application's schema named with its owner, cannot be
	 * replaced in the test's edition, under its owner (#742), or {@code null} when it can: {@code named} starts a
	 * refusal, and {@code throughSynonym} says how to call it through a synonym instead. The owner has to edition its
	 * packages, or the body would be replaced for good; the schema of the mocks needs {@code CREATE ANY PROCEDURE} to
	 * replace it, and the owner {@code EXECUTE} on {@code PENITENT_MOCK}, through which the body, running with the
	 * owner's rights, records its calls. {@code penitent-mock-admin-other-schema.sql} sees to all three. A wrapped body
	 * cannot be read.
	 */
	private String refusalUnderOwner(RoutineMetadata routine, Connection connection, String whose, String named,
			String throughSynonym) throws SQLException {
		String owner = routine.schema();
		String name = routine.packageName();
		String pkg = packageOf(routine);
		String prepare = "as a DBA, apply penitent-mock-admin-other-schema.sql, with schema " + schema
				+ " and other_schema " + owner + ", or call PlsqlMocks.prepareOtherSchema(admin, \"" + schema + "\", \""
				+ owner + "\")";
		// a noneditioned package has no edition; the spec's row shows it with EXECUTE alone, unlike the body's
		if (values(connection, "SELECT EDITION_NAME FROM ALL_OBJECTS WHERE OWNER = ? AND OBJECT_NAME = ? AND OBJECT_TYPE"
				+ " = 'PACKAGE' AND EDITION_NAME IS NOT NULL", owner, name).isEmpty()) {
			return named + ", so a call there never reaches a mock of it unless the mocks replace its body in the test's"
					+ " edition, and " + owner + " does not edition its packages, so that would replace it for good. "
					+ throughSynonym + "; or, on a test database, let the mocks replace it in the test's edition: "
					+ prepare + ", which enables editions in " + owner + " for good and lets " + schema
					+ " create or replace code in any schema";
		}
		if (!strings(connection, "SELECT PRIVILEGE FROM SESSION_PRIVS").contains("CREATE ANY PROCEDURE")) {
			return named + ", so the mocks replace its body in the test's edition, under " + owner + ", which needs"
					+ " CREATE ANY PROCEDURE, and " + schema + " lacks it. On a test database, " + prepare
					+ ", and stub it again";
		}
		if (values(connection, "SELECT 1 FROM USER_TAB_PRIVS_MADE WHERE GRANTEE IN (?, 'PUBLIC') AND TABLE_NAME ="
				+ " 'PENITENT_MOCK' AND PRIVILEGE = 'EXECUTE'", owner).isEmpty()) {
			return named + ", so the mocks replace its body in the test's edition, under " + owner + ", where it"
					+ " records its calls through " + schema + ".PENITENT_MOCK, and " + owner + " lacks EXECUTE on it."
					+ " On a test database, " + prepare + ", and stub it again";
		}
		List<String> body = values(connection, "SELECT TEXT FROM ALL_SOURCE WHERE OWNER = ? AND NAME = ? AND TYPE ="
				+ " 'PACKAGE BODY' AND LINE = 1", owner, name);
		// a wrapped source's first row holds many lines, the first ending in "wrapped"
		if (!body.isEmpty() && body.get(0).lines().findFirst().orElse("").toUpperCase(Locale.ROOT)
				.matches(".*\\bWRAPPED\\s*$")) {
			return pkg + " " + whose + ", and its body is wrapped, so the mocks cannot replace it in the test's"
					+ " edition. Put a package of " + schema + " in front of it, which the code under test calls, and"
					+ " stub that one";
		}
		return null;
	}

	/** The units of {@code units}, up to {@link #UNITS_NAMED} of them, and how many more. */
	private static String named(List<String> units) {
		return named(units, "units");
	}

	/** {@code names}, up to {@link #UNITS_NAMED} of them, and how many more, as {@code "and 5 more " + what}. */
	private static String named(List<String> names, String what) {
		return String.join(", ", names.subList(0, Math.min(UNITS_NAMED, names.size())))
				+ (names.size() > UNITS_NAMED ? " and " + (names.size() - UNITS_NAMED) + " more " + what : "");
	}

	/** The name the code calls {@code routine}'s package of another schema by, its synonym's: the copy's name. */
	private static String copyName(RoutineMetadata routine) {
		String via = routine.via();
		return via.substring(via.lastIndexOf('.') + 1).replace("\"", "");
	}

	/** How many rounds a copy's spec is compiled again with a name {@code PLS-00201} gave qualified. */
	private static final int QUALIFYING_ROUNDS = 8;

	/** A name {@code PLS-00201} gives, its first part taken: {@code OSO_CODES} of {@code OSO_CODES.CODE}, say. */
	private static final Pattern UNDECLARED = Pattern.compile("PLS-00201: identifier '([^'.]+)(?:\\.[^']*)?' must be"
			+ " declared");

	/**
	 * Compiles in the test's edition a copy of {@code routine}'s package of Oracle's (#658, phase 2), or of another
	 * application's schema (#737), its spec and a
	 * body whose every routine calls Oracle's, see {@link OracleCopy}, and compiles there again the editioned units of
	 * the schema that call it without its owner, through its public synonym: compiled before, they still call Oracle's
	 * package, until compiled where the copy is. Gives why it cannot, with nothing of it left in the edition, or
	 * {@code null} once it is there. Through a private synonym of the schema, which it editions, the copy takes a name
	 * of the mocks' own, and the synonym is replaced in the edition, pointing to it. A name the spec gives without its owner, which Oracle's packages resolve as
	 * {@code SYS}'s and the copy does not, is given its owner when that owner has an object of the name.
	 */
	private String copied(RoutineMetadata routine, Connection connection, String whose) throws SQLException {
		String owner = routine.schema();
		String name = routine.packageName();
		String pkg = packageOf(routine);
		String copyName = copyName(routine);
		// a private synonym of the name, which the schema editions, as the checks before said: the copy takes a name of
		// the mocks', and the synonym, replaced in the edition, points to it; the units calling through it follow, as
		// they would a synonym pointed elsewhere, without being compiled again
		boolean synonym = !values(connection, "SELECT 1 FROM USER_SYNONYMS WHERE SYNONYM_NAME = ?", copyName).isEmpty();
		String object = synonym ? "PENITENT_COPY_" + edition.substring(PREFIX.length()) + "_" + (copies.size() + 1)
				: copyName;
		String mock = synonym ? "a mock of it, a package of " + schema + " that the synonym " + copyName
				+ " points to in the test's edition" : "a mock of it, a package of " + schema + " named " + copyName
						+ " in the test's edition";
		String instead = "Put a package of " + schema + " in front of it, which the code under test calls, and stub"
				+ " that one";
		String source;
		try (CallableStatement read = connection.prepareCall("DECLARE l SYS.DBMS_PREPROCESSOR.SOURCE_LINES_T;"
				+ " t CLOB; i PLS_INTEGER; BEGIN l := SYS.DBMS_PREPROCESSOR.GET_POST_PROCESSED_SOURCE('PACKAGE', ?, ?);"
				+ " i := l.FIRST; WHILE i IS NOT NULL LOOP t := t || l(i) || CHR(10); i := l.NEXT(i); END LOOP;"
				+ " ? := t; END;")) {
			read.setString(1, owner);
			read.setString(2, name);
			read.registerOutParameter(3, java.sql.Types.CLOB);
			read.execute();
			source = read.getString(3);
		}
		OracleCopy copy = OracleCopy.of(owner, name, source == null ? "" : source, schema, object);
		if (!copy.obstacles().isEmpty()) {
			return pkg + " " + whose + ", and " + mock + ", cannot stand for it: " + obstacles(copy.obstacles()) + ". "
					+ instead;
		}
		// the copy, spec and body, takes the real spec's compiler settings, which EXECUTE on it shows: the real body
		// answers the routines without a stub, with its own (#744)
		Map<String, String> settings = realCompilerSettings(connection, owner, name, "PACKAGE");
		List<String> errors = compileInEdition(connection, copy.spec(), schema, object, "PACKAGE", settings);
		for (int round = 0; round < QUALIFYING_ROUNDS && !errors.isEmpty(); round++) {
			OracleCopy qualified = copy;
			for (String error : errors) {
				java.util.regex.Matcher undeclared = UNDECLARED.matcher(error);
				if (undeclared.find() && !values(connection, "SELECT 1 FROM ALL_OBJECTS WHERE OWNER = ? AND"
						+ " OBJECT_NAME = ?", owner, undeclared.group(1).toUpperCase(Locale.ROOT)).isEmpty()) {
					qualified = qualified.qualifying(undeclared.group(1), owner);
				}
			}
			if (qualified == copy) {
				break;
			}
			copy = qualified;
			errors = compileInEdition(connection, copy.spec(), schema, object, "PACKAGE", settings);
		}
		if (errors.isEmpty()) {
			String elsewhere = resolvedElsewhere(connection, owner, name, object);
			if (elsewhere != null) {
				dropCopy(connection, object);
				return pkg + " " + whose + ", and " + mock + ", cannot stand for it: its spec names " + elsewhere
						+ ". " + instead;
			}
			errors = compileInEdition(connection, copy.body(), schema, object, "PACKAGE BODY", settings);
		}
		if (!errors.isEmpty()) {
			dropCopy(connection, object);
			return pkg + " " + whose + ", and " + mock + ", does not compile there:\n  " + String.join("\n  ", errors)
					+ "\n" + instead;
		}
		for (String[] unit : rows(connection, "SELECT d.NAME, d.TYPE FROM USER_DEPENDENCIES d WHERE"
				+ " d.REFERENCED_OWNER = 'PUBLIC' AND d.REFERENCED_NAME = ? AND d.REFERENCED_TYPE = 'SYNONYM' AND d.TYPE"
				+ " <> 'SYNONYM' ORDER BY 1, 2", copyName)) {
			List<String> unitErrors = recompileInEdition(connection, unit[0], unit[1]);
			if (!unitErrors.isEmpty()) {
				dropCopy(connection, object);
				return pkg + " " + whose + ", and " + unit[0] + " (" + unit[1] + "), which calls it, does not"
						+ " compile against " + mock + ":\n  " + String.join("\n  ", unitErrors) + "\n" + instead;
			}
		}
		if (synonym) {
			try {
				EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + edition);
				EditionDataSource.execute(connection, "CREATE OR REPLACE SYNONYM \"" + schema + "\".\"" + copyName
						+ "\" FOR \"" + schema + "\".\"" + object + "\"");
			} catch (SQLException e) {
				dropCopy(connection, object);
				throw e;
			} finally {
				EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + defaultEdition);
			}
		}
		bodies.put(pkg, copy.body());
		compilerSettings.put(pkg, settings);
		copies.put(pkg, object);
		dataSource.recompiled(pkg, "the copy of " + pkg + ", a package of " + schema + " named " + object
				+ (synonym ? ", the synonym " + copyName + " pointing to it" : ""));
		return null;
	}

	/**
	 * A name the copy's spec, compiled in the test's edition as {@code object}, resolves to another object than
	 * {@code owner.name}'s spec does, as {@code "N, which is O.N (TABLE) there and S.N (TABLE) in the mock"}, or
	 * {@code null} when there is none (#737). A name the spec gives without its owner resolves in the schema of the
	 * mocks first, so an object of it of the same name, a table whose column's {@code %TYPE} a parameter takes, say,
	 * would give the copy another type than the package's, which a value would pass through converted. Each object the
	 * copy depends on, the package itself aside, is to be one the package's spec depends on, a synonym taken as the
	 * object it points to: the dictionary records a dependency on a synonym, not on its object. Where
	 * {@code ALL_DEPENDENCIES} shows none of the package's, only an object of the schema of the mocks is refused.
	 */
	private String resolvedElsewhere(Connection connection, String owner, String name, String object)
			throws SQLException {
		List<String[]> copyReferences;
		try {
			EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + edition);
			copyReferences = rows(connection, "SELECT REFERENCED_OWNER, REFERENCED_NAME, REFERENCED_TYPE FROM"
					+ " USER_DEPENDENCIES WHERE NAME = ? AND TYPE = 'PACKAGE' ORDER BY 2, 1", object);
		} finally {
			EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + defaultEdition);
		}
		Set<String> theirs = new HashSet<>();
		Map<String, String> theirsByName = new HashMap<>();
		for (String[] reference : rows(connection, "SELECT REFERENCED_OWNER, REFERENCED_NAME, REFERENCED_TYPE FROM"
				+ " ALL_DEPENDENCIES WHERE OWNER = ? AND NAME = ? AND TYPE = 'PACKAGE' ORDER BY 2, 1", owner, name)) {
			String[] resolved = resolved(connection, reference);
			theirs.add(resolved[0] + "." + resolved[1]);
			theirsByName.putIfAbsent(reference[1], label(resolved));
		}
		for (String[] reference : copyReferences) {
			String[] resolved = resolved(connection, reference);
			boolean itself = resolved[0].equals(owner) && resolved[1].equals(name)
					|| resolved[0].equals(schema) && resolved[1].equals(object);
			if (itself || theirs.contains(resolved[0] + "." + resolved[1])
					|| theirs.isEmpty() && !resolved[0].equals(schema)) {
				continue;
			}
			String there = theirsByName.get(reference[1]);
			return reference[1] + ", which is " + (there == null ? label(resolved) + " in the mock, and nothing the"
					+ " package depends on" : there + " there and " + label(resolved) + " in the mock");
		}
		return null;
	}

	/** How many synonyms {@link #resolved} follows, one to another. */
	private static final int SYNONYM_HOPS = 8;

	/**
	 * The object a dependency {@code OWNER, NAME, TYPE} names, through its synonyms, as {@code ALL_SYNONYMS} shows them,
	 * its type as {@code ALL_OBJECTS} gives it; the synonym itself where it cannot be followed.
	 */
	private static String[] resolved(Connection connection, String[] reference) throws SQLException {
		String[] at = reference;
		for (int hop = 0; hop < SYNONYM_HOPS && at[2].equals("SYNONYM"); hop++) {
			List<String[]> target = rows(connection, "SELECT s.TABLE_OWNER, s.TABLE_NAME, (SELECT MIN(o.OBJECT_TYPE)"
					+ " FROM ALL_OBJECTS o WHERE o.OWNER = s.TABLE_OWNER AND o.OBJECT_NAME = s.TABLE_NAME AND"
					+ " o.OBJECT_TYPE NOT LIKE '% BODY') FROM ALL_SYNONYMS s WHERE s.OWNER = ? AND s.SYNONYM_NAME = ?"
					+ " AND s.DB_LINK IS NULL", at[0], at[1]);
			if (target.isEmpty() || target.get(0)[2] == null) {
				break;
			}
			at = target.get(0);
		}
		return at;
	}

	/** A dependency's object as {@code OWNER.NAME (TYPE)}. */
	private static String label(String[] reference) {
		return reference[0] + "." + reference[1] + " (" + reference[2] + ")";
	}

	/** The obstacles of a copy, by kind, as a refusal names them. */
	private static String obstacles(List<OracleCopy.Obstacle> obstacles) {
		StringJoiner reasons = new StringJoiner("; and ");
		for (OracleCopy.Kind kind : OracleCopy.Kind.values()) {
			List<String> names = obstacles.stream().filter(obstacle -> obstacle.kind() == kind)
					.map(OracleCopy.Obstacle::name).distinct().toList();
			if (names.isEmpty()) {
				continue;
			}
			reasons.add(switch (kind) {
				case PIPELINED -> "its spec declares pipelined functions, which the mocks do not call through yet"
						+ " (https://github.com/rponte/penitent/issues/725): ";
				case VARIABLE -> "its spec declares variables, whose state a mock's own would keep apart from Oracle's"
						+ " (https://github.com/rponte/penitent/issues/726): ";
				case CURSOR -> "its spec declares cursors without their queries: ";
				case UNKNOWN -> "its spec declares items the mocks do not know: ";
			} + named(names, switch (kind) {
				case PIPELINED -> "functions";
				case VARIABLE -> "variables";
				case CURSOR -> "cursors";
				case UNKNOWN -> "items";
			}));
		}
		return reasons.toString();
	}

	/** Compiles the unit {@code name} of type {@code type} again in the test's edition, and gives its errors. */
	private List<String> recompileInEdition(Connection connection, String name, String type) throws SQLException {
		String quoted = "\"" + name + "\"";
		String ddl = switch (type) {
			case "PACKAGE" -> "ALTER PACKAGE " + quoted + " COMPILE SPECIFICATION";
			case "PACKAGE BODY" -> "ALTER PACKAGE " + quoted + " COMPILE BODY";
			case "TYPE" -> "ALTER TYPE " + quoted + " COMPILE SPECIFICATION";
			case "TYPE BODY" -> "ALTER TYPE " + quoted + " COMPILE BODY";
			default -> "ALTER " + type + " " + quoted + " COMPILE";
		};
		try {
			return compileInEdition(connection, ddl, schema, name, type, unitCompilerSettings(connection, name, type));
		} catch (SQLException e) {
			return List.of(e.getMessage().strip());
		}
	}

	/** Drops the copy {@code name} from the test's edition, where nothing else of the schema has it. */
	private void dropCopy(Connection connection, String name) throws SQLException {
		try {
			EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + edition);
			EditionDataSource.execute(connection, "DROP PACKAGE \"" + schema + "\".\"" + name + "\"");
		} catch (SQLException e) {
			// not there: its spec did not compile at all
		} finally {
			EditionDataSource.execute(connection, "ALTER SESSION SET EDITION = " + defaultEdition);
		}
	}

	/**
	 * Whether {@code owner} is one of Oracle's own schemas, as {@code ALL_USERS.ORACLE_MAINTAINED} says from 12.1 on;
	 * without that column, only {@code SYS}.
	 */
	private static boolean oracleMaintained(Connection connection, String owner) throws SQLException {
		try {
			return !values(connection, "SELECT 1 FROM ALL_USERS WHERE USERNAME = ? AND ORACLE_MAINTAINED = 'Y'", owner)
					.isEmpty();
		} catch (SQLException e) {
			if (e.getErrorCode() == INVALID_IDENTIFIER) {
				return owner.equals("SYS");
			}
			throw e;
		}
	}

	private static final int INVALID_IDENTIFIER = 904;

	/** The first column of {@code sql}'s rows, {@code binds} bound in order. */
	private static List<String> values(Connection connection, String sql, String... binds) throws SQLException {
		try (PreparedStatement select = connection.prepareStatement(sql)) {
			for (int i = 0; i < binds.length; i++) {
				select.setString(i + 1, binds[i]);
			}
			List<String> rows = new ArrayList<>();
			try (ResultSet rs = select.executeQuery()) {
				while (rs.next()) {
					rows.add(rs.getString(1));
				}
			}
			return rows;
		}
	}

	/**
	 * A standalone routine is compiled into the edition only if its schema editions its type: otherwise the
	 * {@code CREATE OR REPLACE} would replace the real routine, for every session, for good. Packages are checked by
	 * {@code begin()}; standalone routines are not required there, so that a schema without them keeps working.
	 */
	private void requireEditioned(RoutineMetadata routine, Connection connection) throws SQLException {
		if (routine.packageName() != null) {
			return;
		}
		String type = unitType(routine);
		if (!routine.schema().equals(schema)) {
			throw new IllegalStateException(routine.qualifiedName() + " is a standalone " + type + " of the schema "
					+ routine.schema() + ", and the mocks stub standalone routines of the schema of the mocks only, "
					+ schema + ", whose editions can be checked");
		}
		if (!strings(connection, "SELECT OBJECT_TYPE FROM USER_EDITIONED_TYPES").contains(type)) {
			throw new IllegalStateException(routine.qualifiedName() + " is a standalone " + type + ", and " + schema
					+ " does not edition its " + type + " objects, so its stub would replace the real one for every"
					+ " session, for good. On a test database, a DBA can run ALTER USER " + schema
					+ " ENABLE EDITIONS FOR " + type + ", which cannot be undone, or apply penitent-mock-admin.sql again");
		}
	}

	private void requireBegun() {
		if (edition == null) {
			throw new IllegalStateException("the mocks have not begun: call begin() first");
		}
	}

	private static String single(Connection connection, String sql) throws SQLException {
		List<String> values = strings(connection, sql);
		return values.isEmpty() ? null : values.get(0);
	}

	private static List<String> strings(Connection connection, String sql) throws SQLException {
		List<String> values = new ArrayList<>();
		try (PreparedStatement statement = connection.prepareStatement(sql); ResultSet rows = statement.executeQuery()) {
			while (rows.next()) {
				values.add(rows.getString(1));
			}
		}
		return values;
	}
}
