package io.github.rponte.penitent.internal.metadata;

import static io.github.rponte.penitent.internal.metadata.FieldType.Match.DIFFERENT;
import static io.github.rponte.penitent.internal.metadata.FieldType.Match.MAYBE;
import static io.github.rponte.penitent.internal.metadata.FieldType.Match.SAME;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A field's type, from each view of Oracle 12.2's dictionary, as measured there in AL32UTF8 and WE8DEC (#429): the
 * rows below are what {@code ALL_ARGUMENTS}, {@code ALL_TAB_COLUMNS} and {@code ALL_PLSQL_TYPE_ATTRS} gave for the
 * same column of a table, a cursor over it and a cursor over expressions.
 */
class FieldTypeTest {

	// ALL_ARGUMENTS: data_type, data_length, data_precision, data_scale, char_length, char_used, type_owner, type_name
	private static FieldType argument(String type, Integer length, Integer precision, Integer scale,
			Integer charLength, String charUsed) {
		return FieldType.ofArgument(type, length, precision, scale, charLength, charUsed, null, null);
	}

	// ALL_TAB_COLUMNS: data_type, data_type_owner, data_length, data_precision, data_scale, char_length, char_used
	private static FieldType column(String type, Integer length, Integer precision, Integer scale, Integer charLength,
			String charUsed) {
		return FieldType.ofColumn(type, null, length, precision, scale, charLength, charUsed);
	}

	// ALL_PLSQL_TYPE_ATTRS: attr_type_name, attr_type_owner, length, precision, scale, char_used
	private static FieldType attribute(String type, Integer length, Integer precision, Integer scale, String charUsed) {
		return FieldType.ofAttribute(type, null, length, precision, scale, charUsed);
	}

	@Test
	@DisplayName("a NUMBER(10,2) is the same in the three views, and not a NUMBER(10)'s")
	void number_with_a_scale() {
		FieldType argument = argument("NUMBER", 22, 10, 2, 0, "0");
		assertThat(argument.compare(column("NUMBER", 22, 10, 2, 0, null))).isEqualTo(SAME);
		assertThat(argument.compare(attribute("NUMBER", null, 10, 2, "B"))).isEqualTo(SAME);
		assertThat(argument.compare(column("NUMBER", 22, 10, 0, 0, null))).isEqualTo(DIFFERENT);
		assertThat(argument.compare(attribute("NUMBER", null, 10, 0, "B"))).isEqualTo(DIFFERENT);
	}

	@Test
	@DisplayName("a NUMBER(10)'s scale 0 is empty in ALL_ARGUMENTS")
	void number_of_scale_zero() {
		FieldType argument = argument("NUMBER", 22, 10, null, 0, "0");
		assertThat(argument.compare(column("NUMBER", 22, 10, 0, 0, null))).isEqualTo(SAME);
		assertThat(argument.compare(attribute("NUMBER", null, 10, 0, "B"))).isEqualTo(SAME);
	}

	@Test
	@DisplayName("NUMBER(*,2) and INTEGER: no precision in ALL_TAB_COLUMNS, 38 in ALL_ARGUMENTS")
	void number_of_the_largest_precision() {
		assertThat(argument("NUMBER", 22, 38, 2, 0, "0").compare(column("NUMBER", 22, null, 2, 0, null)))
				.isEqualTo(SAME);
		assertThat(argument("NUMBER", 22, 38, null, 0, "0").compare(column("NUMBER", 22, null, 0, 0, null)))
				.isEqualTo(SAME);
	}

	@Test
	@DisplayName("a NUMBER without a precision holds any number, as a cursor's column of INTEGER or of an expression does")
	void number_without_a_precision() {
		// measured on 12.2: such a cursor's %ROWTYPE field keeps 1.23456789 whole, the table's rounds it
		FieldType ofCursor = argument("NUMBER", 22, null, null, 0, "0");
		assertThat(ofCursor.known()).isTrue();
		assertThat(ofCursor.compare(attribute("NUMBER", null, null, null, "B"))).isEqualTo(SAME);
		assertThat(ofCursor.compare(column("NUMBER", 22, null, null, 0, null))).isEqualTo(SAME);
		assertThat(ofCursor.compare(attribute("NUMBER", null, 10, 2, "B"))).isEqualTo(DIFFERENT);
		// a table's INTEGER is NUMBER(38), which rounds: not a cursor's column of it
		assertThat(column("NUMBER", 22, null, 0, 0, null).compare(attribute("NUMBER", null, null, null, "B")))
				.isEqualTo(DIFFERENT);
		assertThat(argument("NUMBER", 22, 38, null, 0, "0").compare(attribute("NUMBER", null, null, null, "B")))
				.isEqualTo(DIFFERENT);
	}

	@Test
	@DisplayName("a FLOAT's precision: known in ALL_ARGUMENTS and ALL_TAB_COLUMNS, not in ALL_PLSQL_TYPE_ATTRS (REAL)")
	void float_precision() {
		FieldType throughTable = argument("FLOAT", 22, 10, -127, 0, "0");
		FieldType throughCursor = argument("FLOAT", 22, 13, -127, 0, "0");
		assertThat(throughTable.compare(column("FLOAT", 22, 10, null, 0, null))).isEqualTo(SAME);
		assertThat(throughTable.compare(column("FLOAT", 22, 126, null, 0, null))).isEqualTo(DIFFERENT);
		assertThat(throughCursor.compare(column("FLOAT", 22, 10, null, 0, null))).isEqualTo(DIFFERENT);
		assertThat(throughCursor.compare(attribute("REAL", null, null, null, "B"))).isEqualTo(MAYBE);
		assertThat(attribute("REAL", null, null, null, "B").known()).isFalse();
		assertThat(throughCursor.compare(argument("NUMBER", 22, 10, null, 0, "0"))).isEqualTo(DIFFERENT);
	}

	@Test
	@DisplayName("a TIMESTAMP's fraction: in DATA_PRECISION, empty for 0, in ALL_ARGUMENTS; in the name and the scale"
			+ " in the others")
	void timestamp_fraction() {
		FieldType six = argument("TIMESTAMP", null, 6, null, 0, "0");
		assertThat(six.compare(column("TIMESTAMP(6)", 11, null, 6, 0, null))).isEqualTo(SAME);
		assertThat(six.compare(attribute("TIMESTAMP", null, null, 6, "B"))).isEqualTo(SAME);
		assertThat(six.compare(attribute("TIMESTAMP", null, null, 0, "B"))).isEqualTo(DIFFERENT);
		FieldType zero = argument("TIMESTAMP", null, null, null, 0, "0");
		assertThat(zero.compare(column("TIMESTAMP(0)", 7, null, 0, 0, null))).isEqualTo(SAME);
		assertThat(zero.compare(attribute("TIMESTAMP", null, null, 0, "B"))).isEqualTo(SAME);
	}

	@Test
	@DisplayName("a TIMESTAMP WITH TIME ZONE and WITH LOCAL TIME ZONE: TZ in ALL_PLSQL_TYPE_ATTRS")
	void timestamp_with_time_zone_spelled() {
		assertThat(argument("TIMESTAMP WITH TIME ZONE", null, 3, null, 0, "0")
				.compare(attribute("TIMESTAMP WITH TZ", null, null, 3, "B"))).isEqualTo(SAME);
		assertThat(argument("TIMESTAMP WITH TIME ZONE", null, 3, null, 0, "0")
				.compare(column("TIMESTAMP(3) WITH TIME ZONE", 13, null, 3, 0, null))).isEqualTo(SAME);
		assertThat(argument("TIMESTAMP WITH LOCAL TIME ZONE", null, 6, null, 0, "0")
				.compare(attribute("TIMESTAMP WITH LOCAL TZ", null, null, 6, "B"))).isEqualTo(SAME);
		assertThat(argument("TIMESTAMP WITH LOCAL TIME ZONE", null, 6, null, 0, "0")
				.compare(attribute("TIMESTAMP WITH TZ", null, null, 6, "B"))).isEqualTo(DIFFERENT);
		assertThat(argument("TIMESTAMP WITH TIME ZONE", null, 6, null, 0, "0")
				.compare(attribute("TIMESTAMP", null, null, 6, "B"))).isEqualTo(DIFFERENT);
	}

	@Test
	@DisplayName("an interval's leading precision and fraction")
	void intervals() {
		FieldType daySecond = argument("INTERVAL DAY TO SECOND", null, 4, 3, 0, "0");
		assertThat(daySecond.compare(column("INTERVAL DAY(4) TO SECOND(3)", 11, 4, 3, 0, null))).isEqualTo(SAME);
		assertThat(daySecond.compare(attribute("INTERVAL DAY TO SECOND", null, 4, 3, "B"))).isEqualTo(SAME);
		assertThat(daySecond.compare(attribute("INTERVAL DAY TO SECOND", null, 4, 0, "B"))).isEqualTo(DIFFERENT);
		FieldType yearMonth = argument("INTERVAL YEAR TO MONTH", null, 4, null, 0, "0");
		assertThat(yearMonth.compare(column("INTERVAL YEAR(4) TO MONTH", 5, 4, 0, 0, null))).isEqualTo(SAME);
		assertThat(yearMonth.compare(attribute("INTERVAL YEAR TO MONTH", null, 4, null, "B"))).isEqualTo(SAME);
		assertThat(yearMonth.compare(attribute("INTERVAL YEAR TO MONTH", null, 2, null, "B"))).isEqualTo(DIFFERENT);
	}

	@Test
	@DisplayName("a string's length, in its semantics, whatever the bytes of the character set")
	void strings() {
		// VARCHAR2(20 CHAR): 80 bytes in AL32UTF8, 20 in WE8DEC
		FieldType chars = argument("VARCHAR2", 80, null, null, 20, "C");
		assertThat(chars.compare(column("VARCHAR2", 20, null, null, 20, "C"))).isEqualTo(SAME);
		assertThat(chars.compare(attribute("VARCHAR2", 20, null, null, "C"))).isEqualTo(SAME);
		assertThat(chars.compare(attribute("VARCHAR2", 20, null, null, "B"))).isEqualTo(DIFFERENT);
		assertThat(chars.compare(attribute("VARCHAR2", 2, null, null, "C"))).isEqualTo(DIFFERENT);
		assertThat(argument("CHAR", 5, null, null, 5, "B").compare(attribute("CHAR", 10, null, null, "B")))
				.isEqualTo(DIFFERENT);
		assertThat(argument("CHAR", 5, null, null, 5, "B").compare(attribute("VARCHAR2", 5, null, null, "B")))
				.isEqualTo(DIFFERENT);
		// NVARCHAR2(20): 40 bytes, 20 characters
		assertThat(argument("NVARCHAR2", 40, null, null, 20, "C").compare(attribute("NVARCHAR2", 20, null, null, "C")))
				.isEqualTo(SAME);
	}

	@Test
	@DisplayName("a RAW's length in bytes")
	void raw() {
		assertThat(argument("RAW", 16, null, null, 0, "0").compare(column("RAW", 16, null, null, 0, null)))
				.isEqualTo(SAME);
		assertThat(argument("RAW", 16, null, null, 0, "0").compare(attribute("RAW", 2, null, null, "B")))
				.isEqualTo(DIFFERENT);
	}

	@Test
	@DisplayName("an OBJECT by its owner and name; a DATE, a LOB, a BINARY_DOUBLE by its type alone")
	void named_and_plain() {
		FieldType point = FieldType.ofArgument("OBJECT", null, null, null, 0, "0", "P429", "POINT_T");
		assertThat(point.compare(FieldType.ofColumn("POINT_T", "P429", 1, null, null, 0, null))).isEqualTo(SAME);
		assertThat(point.compare(FieldType.ofAttribute("POINT_T", "P429", null, null, null, "B"))).isEqualTo(SAME);
		assertThat(point.compare(FieldType.ofAttribute("POINT_T", "OTHER", null, null, null, "B"))).isEqualTo(DIFFERENT);
		assertThat(argument("DATE", null, null, null, 0, "0").compare(attribute("DATE", null, null, null, "B")))
				.isEqualTo(SAME);
		assertThat(argument("CLOB", null, null, null, 0, "0").compare(attribute("CLOB", 0, null, null, "B")))
				.isEqualTo(SAME);
		assertThat(argument("NCLOB", null, null, null, 0, "0").compare(attribute("CLOB", 0, null, null, "B")))
				.isEqualTo(DIFFERENT);
		assertThat(argument("BINARY_DOUBLE", null, null, null, 0, "0").compare(column("BINARY_DOUBLE", 8, null, null,
				0, null))).isEqualTo(SAME);
	}

	@Test
	@DisplayName("fields in order: DIFFERENT if one is, MAYBE if one may be, SAME if all are, and of the same count")
	void fields() {
		FieldType number = argument("NUMBER", 22, 10, 2, 0, "0");
		FieldType floating = argument("FLOAT", 22, 126, -127, 0, "0");
		FieldType real = attribute("REAL", null, null, null, "B");
		FieldType date = argument("DATE", null, null, null, 0, "0");
		assertThat(FieldType.Match.of(List.of(number, date), List.of(number, date))).isEqualTo(SAME);
		assertThat(FieldType.Match.of(List.of(floating, date), List.of(real, date))).isEqualTo(MAYBE);
		assertThat(FieldType.Match.of(List.of(floating, date), List.of(date, real))).isEqualTo(DIFFERENT);
		assertThat(FieldType.Match.of(List.of(number), List.of(number, date))).isEqualTo(DIFFERENT);
		assertThat(FieldType.Match.of(List.of(), List.of())).isEqualTo(DIFFERENT);
	}
}
