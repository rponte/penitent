package io.github.rponte.penitent.internal.proxy;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlFeature;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.exception.PlsqlExceptionTranslator;
import io.github.rponte.penitent.exception.PlsqlFailure;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.binding.StructShapeMismatch;
import io.github.rponte.penitent.internal.convert.TemporaryLobs;
import io.github.rponte.penitent.internal.driver.DriverBoundary;
import io.github.rponte.penitent.internal.driver.DriverFailure;
import io.github.rponte.penitent.internal.driver.DriverProfile;
import io.github.rponte.penitent.internal.metadata.Dictionary.SqlFailure;
import io.github.rponte.penitent.internal.metadata.ReturnType;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;

/**
 * The handler behind each proxy that {@code PlsqlPackages} creates: it answers the default and
 * {@link Object} methods itself, and turns every other one into a call, of a routine or of an
 * anonymous block, on the connection its {@link Connections} hand out.
 *
 * <p>What it reads from the dictionary lives in {@code routines} and {@code blocks}; a handler derived
 * for another connection shares them, so a view bound to a connection reads nothing again.
 */
public final class RoutineInvocationHandler implements InvocationHandler {

	private final Class<?> type;
	private final Connections connections;
	private final PlsqlSettings settings;
	private final PlsqlExceptionTranslator translator;
	/**
	 * {@code failure}, a type the call sent that the database no longer takes, saying what it most likely means, with
	 * its code and cause kept: {@code ORA-21700: object does not exist or is marked for deletion}, the session's object
	 * of the type gone, or, on Oracle 11.2, {@code ORA-00902: invalid datatype} with no {@code ORA-06512}, as when the
	 * type was replaced in the database with {@code FORCE} since this proxy described it (#184, A3; #691). Not the
	 * routine's error (see {@link PlsqlFailure#raisedByRoutine}); the next call, its types read again, works.
	 */
	private static PlsqlFailure typeReplaced(PlsqlFailure failure) {
		java.sql.SQLException cause = failure.cause();
		return new PlsqlFailure(failure.sql(), new java.sql.SQLException(cause.getMessage() + "\nA type this call uses"
				+ " was most likely replaced in the database since this proxy described it, as CREATE OR REPLACE TYPE"
				+ " ... FORCE does" + (cause.getErrorCode() == 21700 ? ": the session no longer has its object" : "")
				+ ". This proxy reads its types again on the next call.", cause.getSQLState(), cause.getErrorCode(),
				cause), failure.phase());
	}

	/** {@code ORA-17072}: the driver refused a value longer than its attribute, field or element declares. */
	static final int TOO_LARGE = 17072;

	/**
	 * {@code failure}, saying what {@code ORA-17072} means, with its code and cause kept (#431): the driver names
	 * neither the attribute nor its length. The library refuses, before the call, a value longer than an attribute, a
	 * field or a collection's element declares (#458); this is for what it could not count, as where the driver would
	 * not say the database's character set.
	 */
	static PlsqlFailure tooLarge(PlsqlFailure failure) {
		java.sql.SQLException cause = failure.cause();
		return new PlsqlFailure(failure.sql(), new java.sql.SQLException(cause.getMessage() + "\nThe driver refused"
				+ " a value longer than the type it goes to declares, counted in bytes in the database's character set."
				+ " Shorten it in Java, as the routine expects, or declare the type longer.", cause.getSQLState(),
				cause.getErrorCode(), cause), failure.phase());
	}

	/** The proxy's types, which a value of another shape clears (#183). */
	private final TypeCache types;
	private final RoutineCall routines;
	private final BlockCall blocks;
	private final ValueEncoder encoder;

	/**
	 * @param settings what applies to the interface, its exception translator set: the bind of an interface that does
	 *            not declare one, the converters and the translator
	 */
	public RoutineInvocationHandler(Class<?> type, DataSource dataSource, PlsqlSettings settings) {
		// a driver older than the library's minimum fails as the application starts, not on its calls (#400)
		DriverProfile.requireSupportedDriverOnTheClasspath();
		this.type = type;
		this.connections = new Connections.FromDataSource(dataSource);
		this.settings = settings;
		this.translator = settings.exceptionTranslator().orElseThrow();
		this.types = new TypeCache(settings.converters(),
				settings.isEnabled(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR),
				settings.isEnabled(PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS));
		this.encoder = new ValueEncoder(types);
		ValueDecoder decoder = new ValueDecoder(types);
		this.routines = new RoutineCall(type, settings.bind(), types, encoder, decoder);
		this.blocks = new BlockCall(types, encoder, decoder);
	}

	private RoutineInvocationHandler(RoutineInvocationHandler original, Connections connections) {
		this.type = original.type;
		this.connections = connections;
		this.settings = original.settings;
		this.translator = original.translator;
		this.routines = original.routines;
		this.blocks = original.blocks;
		this.encoder = original.encoder;
		this.types = original.types;
	}

	public Class<?> type() {
		return type;
	}

	/**
	 * The settings the proxy was created with, its exception translator set: for a tool that has to describe the
	 * interface as the proxy does, such as the mocks of {@code penitent-test} (#395).
	 */
	public PlsqlSettings settings() {
		return settings;
	}

	/**
	 * The same handler, with the same caches, settings and translator, bound to {@code connection}:
	 * every call runs on it, and it is never closed, committed or rolled back.
	 */
	public RoutineInvocationHandler boundTo(Connection connection, Runnable guard) {
		return new RoutineInvocationHandler(this, new Connections.Bound(connection, guard));
	}

	/**
	 * A proxy of the {@code DataSource} a {@code PlsqlTransaction} of this thread is open on would take
	 * another connection, and run outside the transaction: refused, so that it cannot go unnoticed.
	 */
	private void refuseOutsideTheTransaction() {
		if (connections instanceof Connections.FromDataSource fromDataSource
				&& TransactionScope.isOpenOn(fromDataSource.dataSource())) {
			throw new IllegalStateException(type.getName() + " uses the DataSource of the PlsqlTransaction open on this"
					+ " thread, and would run outside it: call it through tx.using(...)");
		}
	}

	@Override
	public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
		if (method.isDefault()) {
			return invokeDefault(proxy, method, args);
		}
		if (method.getDeclaringClass() == Object.class) {
			return invokeObjectMethod(proxy, method, args);
		}

		Object[] arguments = args == null ? new Object[0] : args;
		try {
			ReturnType.requireNoOptionalParameter(method);
		} catch (PlsqlMappingException e) {
			throw MappingMessages.of(method, e);
		}
		refuseOutsideTheTransaction();
		boolean lobs = TemporaryLobs.open();
		try (Connections.Lease lease = connections.acquire()) {
			// behind the boundary, where a runtime exception of the driver is told from the library's (#147)
			Connection connection = DriverBoundary.wrap(lease.connection());
			PlsqlBlock block = method.getAnnotation(PlsqlBlock.class);
			Object result = block != null
					? blocks.call(method, block, arguments, connection)
					: routines.call(method, arguments, connection);
			return ReturnType.wrap(method, result);
		} catch (PlsqlMappingException e) {
			throw MappingMessages.of(method, e);
		} catch (DriverFailure e) {
			throw driverFailure(method, e);
		} catch (SqlFailure e) {
			if (e.failure().cause() instanceof StructShapeMismatch) {
				// a value came back in a shape the proxy's types do not describe: the next call reads them again (#183)
				types.clear();
			}
			int code = e.failure().cause().getErrorCode();
			if (code == 21700 || code == 902 && (e.failure().phase() == PlsqlFailure.Phase.EXECUTION
					|| e.failure().phase() == PlsqlFailure.Phase.RESULT) && !e.failure().raisedByRoutine()) {
				// on 11.2, a value sent again in the old shape of its type gives ORA-00600 and closes the connection
				types.clear();
				throw translator.translate(typeReplaced(e.failure()));
			}
			if (e.failure().cause().getErrorCode() == TOO_LARGE) {
				throw translator.translate(tooLarge(e.failure()));
			}
			throw translator.translate(e.failure());
		} catch (SQLException e) {
			throw translator.translate(new PlsqlFailure(null, e, PlsqlFailure.Phase.CONNECTION));
		} finally {
			TemporaryLobs.close(lobs);
		}
	}

	/**
	 * The routine a call of {@code method} would run, read from the dictionary as the call reads it, and
	 * cached as the call caches it: for a tool that has to know the routine behind a method, such as the
	 * mocks of {@code penitent-test}.
	 */
	public RoutineMetadata describe(Method method) {
		try (Connections.Lease lease = connections.acquire()) {
			return routines.describeOnce(method, DriverBoundary.wrap(lease.connection()));
		} catch (PlsqlMappingException e) {
			throw MappingMessages.of(method, e);
		} catch (DriverFailure e) {
			throw driverFailure(method, e);
		} catch (SqlFailure e) {
			throw translator.translate(e.failure());
		} catch (SQLException e) {
			throw translator.translate(new PlsqlFailure(null, e, PlsqlFailure.Phase.CONNECTION));
		}
	}

	/**
	 * {@code value} as the return value of {@code method}, encoded as a call would decode it backwards, on
	 * {@code connection}: through the method's converter and {@code @PlsqlBoolean}, to a {@code Struct} for an object
	 * type, an {@code Array} for a collection, and the driver's value for a scalar, without the temporary LOB a call
	 * would bind. For a tool that writes the value elsewhere, such as the mocks of {@code penitent-test}, which write
	 * it as PL/SQL.
	 */
	public Object encodeReturn(Method method, Object value, Connection connection) {
		return encoded(() -> routines.encodeReturn(method, value, connection), method);
	}

	/**
	 * {@code value}, given for the {@code index}-th Java parameter of {@code method}, as a call would send it to the
	 * Oracle parameter that Java parameter binds, by position or by name, with its converter and
	 * {@code @PlsqlBoolean}; as {@link #encodeReturn} for the rest.
	 */
	public Object encodeParameter(Method method, int index, Object value, Connection connection) {
		return encoded(() -> routines.encodeParameter(method, index, value, connection), method);
	}

	/**
	 * What a comparison by value of the {@code index}-th Java parameter of {@code method} leaves out, as paths of
	 * Oracle attribute names, {@code "*"} for each element of a collection: the attributes its classes ignore, at any
	 * depth, and those {@code fields} map, Java fields nested with a dot. For a tool that compares values as the
	 * database has them, such as the mocks of {@code penitent-test} (#322).
	 *
	 * @throws IllegalArgumentException for a field there is not
	 */
	public List<List<String>> leftOut(Method method, int index, List<String> fields, Connection connection) {
		try {
			return routines.leftOut(method, index, fields, connection);
		} catch (PlsqlMappingException e) {
			throw MappingMessages.of(method, e);
		}
	}

	/**
	 * Whether the {@code index}-th Java parameter of {@code method} goes to the database as a JSON document: a
	 * {@code PlsqlJson}, a {@code PlsqlOut} of one, or a value whose converter's database type is {@code PlsqlJson}.
	 * The Java side only, whatever the Oracle type: for a tool such as the mocks of {@code penitent-test}, which compare
	 * such a value as a document where the parameter is a {@code VARCHAR2} or a {@code CLOB}, not as text.
	 */
	public boolean sendsJsonDocument(Method method, int index) {
		return routines.sendsJsonDocument(method, index);
	}

	/**
	 * A failure of the driver that no phase of the call turned into the library's exception, such as one while the
	 * routine is described outside the dictionary's queries: a mapping failure while binding, and otherwise the
	 * driver's own, with the connection discarded.
	 */
	private RuntimeException driverFailure(Method method, DriverFailure e) {
		if (e.inBinding()) {
			PlsqlMappingException mapping = e.ofBinding("a value");
			return method == null ? mapping : MappingMessages.of(method, mapping);
		}
		return translator.translate(e.ofCall(method == null ? type.getSimpleName() : type.getSimpleName() + "."
				+ method.getName(), null, PlsqlFailure.Phase.PREPARATION).failure());
	}

	@FunctionalInterface
	private interface Encoding {
		Object run() throws SQLException;
	}

	private Object encoded(Encoding encoding, Method method) {
		try {
			return encoding.run();
		} catch (PlsqlMappingException e) {
			throw MappingMessages.of(method, e);
		} catch (SqlFailure e) {
			throw translator.translate(e.failure());
		} catch (SQLException e) {
			throw translator.translate(new PlsqlFailure(null, e, PlsqlFailure.Phase.PREPARATION));
		}
	}

	/**
	 * Checks every method of the interface against the database, on one connection, and leaves what
	 * it read in the caches. The mapping errors are collected, one per method, and thrown together: at
	 * startup, fixing one only to find the next is what this is meant to avoid. A database failure is
	 * not a mapping error, and stops the validation as it would stop a call.
	 */
	public void validate() {
		List<Method> methods = java.util.Arrays.stream(type.getMethods())
				.filter(m -> !m.isDefault() && !java.lang.reflect.Modifier.isStatic(m.getModifiers()))
				.sorted(java.util.Comparator.comparing(Method::getName)
						.thenComparing(m -> java.util.Arrays.toString(m.getParameterTypes())))
				.toList();
		List<PlsqlMappingException> errors = new java.util.ArrayList<>();
		refuseOutsideTheTransaction();
		try (Connections.Lease lease = connections.acquire()) {
			Connection connection = DriverBoundary.wrap(lease.connection());
			// each method's routine first, then which fields are NOT NULL of every RECORD the methods described send, in
			// one round trip for the whole interface, then each method's types (#479); the errors in the methods' order
			Map<Method, PlsqlMappingException> refused = new java.util.HashMap<>();
			List<Method> described = new java.util.ArrayList<>();
			for (Method method : methods) {
				try {
					ReturnType.requireNoOptionalParameter(method);
					PlsqlBlock block = method.getAnnotation(PlsqlBlock.class);
					if (block != null) {
						blocks.validate(method, block, connection);
					} else {
						routines.describeToValidate(method, connection);
						described.add(method);
					}
				} catch (PlsqlMappingException e) {
					refused.put(method, MappingMessages.of(method, e));
				}
			}
			try {
				routines.askNotNull(described, connection);
			} catch (PlsqlMappingException e) {
				// each method asks again, for what it sends, and fails naming its own type
			}
			for (Method method : described) {
				try {
					routines.checkTypes(method, connection);
				} catch (PlsqlMappingException e) {
					refused.put(method, MappingMessages.of(method, e));
				}
			}
			methods.stream().filter(refused::containsKey).map(refused::get).forEach(errors::add);
		} catch (DriverFailure e) {
			throw driverFailure(null, e);
		} catch (SqlFailure e) {
			throw translator.translate(e.failure());
		} catch (SQLException e) {
			throw translator.translate(new PlsqlFailure(null, e, PlsqlFailure.Phase.CONNECTION));
		}
		if (errors.size() == 1) {
			throw new PlsqlMappingException(type.getName() + "." + errors.get(0).getMessage(), errors.get(0));
		}
		if (!errors.isEmpty()) {
			PlsqlMappingException all = new PlsqlMappingException(errors.size() + " methods of " + type.getName()
					+ " do not match the database:" + errors.stream().map(e -> "\n  - " + e.getMessage())
							.collect(java.util.stream.Collectors.joining()));
			errors.forEach(all::addSuppressed);
			throw all;
		}
	}

	/**
	 * {@link InvocationHandler#invokeDefault} only reaches an interface this library can access, that
	 * is, a public one. Any other is called through a lookup with the interface's own access: on the
	 * classpath that always works, and in a module it needs the package to be open to the library.
	 * Whatever the default method throws comes out as it is, without a wrapper.
	 */
	private static Object invokeDefault(Object proxy, Method method, Object[] args) throws Throwable {
		Class<?> declaring = method.getDeclaringClass();
		if (isAccessible(declaring)) {
			return InvocationHandler.invokeDefault(proxy, method, args);
		}
		java.lang.invoke.MethodHandle handle;
		try {
			handle = java.lang.invoke.MethodHandles.privateLookupIn(declaring, java.lang.invoke.MethodHandles.lookup())
					.unreflectSpecial(method, declaring);
		} catch (IllegalAccessException e) {
			throw new PlsqlMappingException(declaring.getName() + "." + method.getName() + " is a default method of"
					+ " a non-public interface, and its package " + declaring.getPackageName() + " is not open to"
					+ " the library; open it to the library's module, or make the interface public", e);
		}
		return handle.bindTo(proxy).invokeWithArguments(args == null ? new Object[0] : args);
	}

	/** Public, and nested only in public types: otherwise the library cannot see it. */
	private static boolean isAccessible(Class<?> type) {
		for (Class<?> current = type; current != null; current = current.getDeclaringClass()) {
			if (!java.lang.reflect.Modifier.isPublic(current.getModifiers())) {
				return false;
			}
		}
		return true;
	}

	/** The identity is the proxy's, which is what the caller sees, not this handler's. */
	private Object invokeObjectMethod(Object proxy, Method method, Object[] args) {
		return switch (method.getName()) {
			case "equals" -> proxy == args[0];
			case "hashCode" -> System.identityHashCode(proxy);
			default -> "PlsqlPackages proxy for " + proxy.getClass().getInterfaces()[0].getName()
					+ (connections instanceof Connections.Bound ? ", bound to a connection" : "");
		};
	}
}
