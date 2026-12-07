package io.github.rponte.penitent;

import java.util.Optional;
import java.util.function.Supplier;

import io.github.rponte.penitent.internal.proxy.PlsqlOutAccess;

/**
 * An {@code OUT} or {@code IN OUT} parameter. It sits at the same position the parameter has in the
 * routine, and the value returned by the database is read with {@link #get()} after the call:
 *
 * <pre>{@code
 * // PROCEDURE add_numbers(p_a NUMBER, p_b NUMBER, p_total OUT NUMBER)
 * void addNumbers(int a, int b, PlsqlOut<Integer> total);
 *
 * PlsqlOut<Integer> total = new PlsqlOut<>();
 * calculator.addNumbers(1, 2, total);
 * total.get(); // 3
 * }</pre>
 *
 * <p>For an {@code IN OUT}, the input value comes from {@link #of(Object)}. {@code T} is the Java
 * type, with the same rules as a return value: a scalar, a composite type, or {@code List<E>} for a
 * collection or cursor. If the call fails, the value stays what it was. {@link PlsqlType} goes on a
 * {@code PlsqlOut} parameter as on any other, to name a collection's or a composite's Oracle type.
 *
 * <p>SQL {@code NULL} is {@code null}, a collection's included, which an empty one is not. {@link #isPresent()},
 * {@link #orElse(Object)}, {@link #orElseGet(Supplier)} and {@link #toOptional()} deal with it as {@code Optional}
 * does, {@code Optional} being a return type only:
 *
 * <pre>{@code
 * PlsqlOut<List<String>> tags = new PlsqlOut<>();
 * customers.tagsOut(3, tags);
 * tags.isPresent();         // false: the collection is NULL
 * tags.orElse(List.of());   // []
 * }</pre>
 *
 * <p>A {@link PlsqlBlock} method takes it too, for outputs besides {@code :result}: the block writes it at a single
 * placeholder, {@code :name}, and an empty one reaches the block as {@code NULL}. There, a cursor and an
 * {@code INDEX BY} are read only, so one holding a value is refused.
 *
 * <p>A new {@code PlsqlOut} holds no value before the call, and keeps it if the call fails; a failure always throws,
 * so that, after a call that returned, no value means SQL {@code NULL}.
 */
public final class PlsqlOut<T> {

	static {
		PlsqlOutAccess.install((out, value) -> out.set(value));
	}

	private T value;

	public PlsqlOut() {
	}

	/** An {@code IN OUT}: the database receives {@code value} and replaces it with whatever it returns. */
	public static <T> PlsqlOut<T> of(T value) {
		PlsqlOut<T> out = new PlsqlOut<>();
		out.value = value;
		return out;
	}

	public T get() {
		return value;
	}

	/** Whether there is a value: {@code false} for SQL {@code NULL}, {@code true} for an empty list. */
	public boolean isPresent() {
		return value != null;
	}

	/** The value, or {@code other} when there is none, as for SQL {@code NULL}. */
	public T orElse(T other) {
		return value != null ? value : other;
	}

	/** The value, or what {@code other} supplies when there is none: {@code other} is called only then. */
	public T orElseGet(Supplier<? extends T> other) {
		return value != null ? value : other.get();
	}

	/** The value as an {@code Optional}, empty for SQL {@code NULL}: for {@code map}, {@code ifPresent} and the rest. */
	public Optional<T> toOptional() {
		return Optional.ofNullable(value);
	}

	@SuppressWarnings("unchecked")
	void set(Object value) {
		this.value = (T) value;
	}

	@Override
	public String toString() {
		return "PlsqlOut[" + value + "]";
	}
}
