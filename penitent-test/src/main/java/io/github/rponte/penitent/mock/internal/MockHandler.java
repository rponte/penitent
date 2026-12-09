package io.github.rponte.penitent.mock.internal;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlSettings;

/**
 * Behind a mock: a call is only recorded, for {@code when}, stubbed, when a {@code doXxx()} waits for it, or
 * checked, when a {@code verify} waits for it. It never reaches the database, and returns the default value of its
 * type.
 */
public final class MockHandler implements InvocationHandler {

	private final MockSession session;
	private final Class<?> type;
	private final PlsqlSettings settings;

	/** @param settings those of the application's proxy the mock stands for, which describe the routines (#395) */
	public MockHandler(MockSession session, Class<?> type, PlsqlSettings settings) {
		this.session = session;
		this.type = type;
		this.settings = settings;
	}

	public MockSession session() {
		return session;
	}

	public Class<?> type() {
		return type;
	}

	public PlsqlSettings settings() {
		return settings;
	}

	@Override
	public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
		if (method.getDeclaringClass() == Object.class) {
			return switch (method.getName()) {
				case "toString" -> "mock of " + type.getName();
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				default -> throw new UnsupportedOperationException(method.getName());
			};
		}
		if (method.isDefault()) {
			return InvocationHandler.invokeDefault(proxy, method, args);
		}
		Recording.refuseUnused();
		Recording.Pending pending = Recording.takePending(proxy);
		Recording.refusePending();
		Object[] arguments = args == null ? new Object[0] : args;
		Invocation invocation = new Invocation(this, method, matchersOf(method, arguments));
		Recording.Verification verification = Recording.takeVerification(proxy);
		if (verification != null) {
			session.verify(invocation, verification.times());
		} else if (pending != null) {
			session.stub(new Stub(invocation, actionFor(method, pending)), null);
		} else {
			Recording.last(invocation);
		}
		return defaultOf(method.getReturnType());
	}

	/** The answer, refused when it does not fit the routine: a value from a procedure, nothing from a function. */
	private static Stub.Action actionFor(Method method, Recording.Pending pending) {
		boolean function = method.getReturnType() != void.class;
		if (pending.action() instanceof Stub.Return returned && returned.function() != function) {
			Recording.reset();
			throw new IllegalStateException(method.getName() + (function
					? " is a function, which returns a value: stub it with doReturn(value), not " + pending.label()
					: " is a procedure, which returns nothing: stub it with doNothing(), and give its OUT values with"
							+ " out(value), not " + pending.label()));
		}
		return pending.action();
	}

	private static List<Matcher> matchersOf(Method method, Object[] arguments) {
		List<Matcher> given = new ArrayList<>(Recording.takeMatchers());
		if (given.isEmpty()) {
			List<Matcher> matchers = new ArrayList<>();
			for (Object argument : arguments) {
				// a PlsqlOut holds what came in, which the session matches by the parameter's mode
				matchers.add(argument instanceof PlsqlOut<?> out ? new Matcher.CameIn(out.get())
						: new Matcher.Equal(argument));
			}
			return matchers;
		}
		for (int i = 0; i < given.size(); i++) {
			if (given.get(i) instanceof Matcher.Equal equal && equal.value() instanceof PlsqlOut<?> out) {
				given.set(i, new Matcher.CameIn(out.get()));
			}
		}
		if (given.size() != arguments.length) {
			Recording.reset();
			throw new IllegalStateException(method.getName() + " takes " + arguments.length + " arguments, and was given "
					+ given.size() + " matchers: a call uses matchers for all of its arguments or for none, so write"
					+ " each plain value as eq(value)");
		}
		return given;
	}

	private static Object defaultOf(Class<?> type) {
		if (!type.isPrimitive() || type == void.class) {
			return null;
		}
		if (type == boolean.class) {
			return false;
		}
		if (type == char.class) {
			return '\0';
		}
		if (type == long.class) {
			return 0L;
		}
		if (type == double.class) {
			return 0d;
		}
		if (type == float.class) {
			return 0f;
		}
		if (type == short.class) {
			return (short) 0;
		}
		if (type == byte.class) {
			return (byte) 0;
		}
		return 0;
	}
}
