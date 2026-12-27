package io.github.rponte.penitent.internal.driver;

import java.sql.CallableStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;

/**
 * An {@code INDEX BY PLS_INTEGER} with its keys (#227), which the driver does not carry: it reads only the values, in
 * the order of the keys, and writes them from index 0. The routine takes a local variable of the collection's type.
 * An {@code IN OUT} is the input, then the output.
 * Read, the block hands back the variable as it is, the values the driver reads, and its keys, walked with
 * {@code FIRST} and {@code NEXT}, in a {@code DBMS_SQL.NUMBER_TABLE}, Oracle's documented table of numbers: two binds,
 * the values first. Measured on 12.2 and 26ai with drivers 19, 21 and 23: sparse and negative keys, a {@code NULL}
 * element, an empty one, elements of a RECORD, of an OBJECT and of a {@code DATE}.
 *
 * <pre>{@code
 * DECLARE penitent_r PKG.NUMBERS; penitent_rk DBMS_SQL.NUMBER_TABLE; penitent_ri PLS_INTEGER; penitent_rj PLS_INTEGER;
 * BEGIN penitent_r := PKG.F;
 * penitent_rj := 0; penitent_ri := penitent_r.FIRST;
 * WHILE penitent_ri IS NOT NULL LOOP penitent_rj := penitent_rj + 1; penitent_rk(penitent_rj) := penitent_ri;
 * penitent_ri := penitent_r.NEXT(penitent_ri); END LOOP; ? := penitent_r; ? := penitent_rk; END;
 * }</pre>
 *
 * Sent, the values go in the collection's type, which the driver writes from index 0, and the keys, a
 * {@code List}'s from 1, in a {@code DBMS_SQL.NUMBER_TABLE}: the block walks both with {@code FIRST} and {@code NEXT},
 * whatever index the driver starts from, and puts each value at its key, in the variable the routine takes.
 *
 * <p>The plan registers the values by the collection's name on the connection, as any collection's, and the keys here.
 */
public final class IndexByKeys implements BlockCarrier {

	/** Oracle's documented table of numbers, an {@code INDEX BY BINARY_INTEGER}, which carries the keys. */
	public static final String KEYS = "SYS.DBMS_SQL.NUMBER_TABLE";

	private final String type;

	/** @param type the collection's name, as PL/SQL declares a variable of it */
	public IndexByKeys(String type) {
		this.type = type;
	}

	@Override
	public String variableType() {
		return type;
	}

	/** The values and the keys of an {@code INDEX BY} sent, bound in a row, the values first. */
	public record Keyed(Object values, Object keys, Object sent) {

		/** What Java sent, as the call log shows it. */
		@Override
		public String toString() {
			return String.valueOf(sent);
		}
	}

	@Override
	public List<String> declarations(String variable) {
		return List.of(variable + " " + type + ";", variable + "v " + type + ";",
				variable + "k DBMS_SQL.NUMBER_TABLE;", variable + "i PLS_INTEGER;", variable + "j PLS_INTEGER;");
	}

	@Override
	public int binds() {
		return 2;
	}

	@Override
	public String input(String variable) {
		return variable + "v := ?; " + variable + "k := ?; " + variable + "i := " + variable + "k.FIRST; " + variable
				+ "j := " + variable + "v.FIRST; WHILE " + variable + "i IS NOT NULL LOOP " + variable + "(" + variable
				+ "k(" + variable + "i)) := " + variable + "v(" + variable + "j); " + variable + "i := " + variable
				+ "k.NEXT(" + variable + "i); " + variable + "j := " + variable + "v.NEXT(" + variable + "j); END LOOP;";
	}

	@Override
	public String output(String variable) {
		return variable + "k.DELETE; " + variable + "j := 0; " + variable + "i := " + variable + ".FIRST; WHILE " + variable
				+ "i IS NOT NULL LOOP " + variable + "j := " + variable + "j + 1; " + variable + "k(" + variable + "j) := "
				+ variable + "i; " + variable + "i := " + variable + ".NEXT(" + variable + "i); END LOOP; ? := "
				+ variable + "; ? := " + variable + "k;";
	}

	/** Registers the keys, at {@code position}, the one after the values'. */
	public void registerKeys(CallableStatement statement, int position) throws SQLException {
		statement.registerOutParameter(position, Types.ARRAY, KEYS);
	}

	/** Binds {@code value}, a {@link Keyed}: the values at {@code position}, the keys at the next one. */
	@Override
	public void bind(CallableStatement statement, int position, Object value) throws SQLException {
		Keyed keyed = (Keyed) value;
		statement.setObject(position, keyed.values());
		statement.setObject(position + 1, keyed.keys());
	}

	/** Not used: an {@code INDEX BY} is never {@code NULL} in PL/SQL, and the plan sends an empty one for it. */
	@Override
	public void bindNull(CallableStatement statement, int position) {
		throw new UnsupportedOperationException("the plan sends an empty INDEX BY for null");
	}

	/** Not used: the plan registers the values by the collection's name on the connection, then the keys. */
	@Override
	public void registerOut(CallableStatement statement, int position) {
		throw new UnsupportedOperationException("the plan registers an INDEX BY's values, then its keys");
	}
}
