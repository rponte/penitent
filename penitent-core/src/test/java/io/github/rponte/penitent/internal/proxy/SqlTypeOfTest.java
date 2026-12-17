package io.github.rponte.penitent.internal.proxy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * The JDBC type of every Oracle type the dictionary gives an argument (#490): each that Penitent carries has its own,
 * and the others have none, refused before the call. No type is text by default, as {@code PLS_INTEGER} was, which
 * then ran another version of an overload with no error (#488).
 */
class SqlTypeOfTest {

	/**
	 * Every {@code DATA_TYPE} that {@code ALL_ARGUMENTS} gives on 12.2, 19c, 21c, 23ai and 26ai, measured: the
	 * application's routines and Oracle's own packages. {@code MLSLABEL}, {@code TIME}, {@code TIME WITH TIME ZONE},
	 * {@code VARARG} and, on 12.2, {@code UNDEFINED} only in {@code SYS}'s and other Oracle schemas' packages.
	 */
	static final List<String> DICTIONARY_TYPES = List.of("BFILE", "BINARY_DOUBLE", "BINARY_FLOAT", "BINARY_INTEGER",
			"BLOB", "BOOLEAN", "CHAR", "CLOB", "DATE", "FLOAT", "INTERVAL DAY TO SECOND", "INTERVAL YEAR TO MONTH", "JSON",
			"LONG", "LONG RAW", "MLSLABEL", "NCHAR", "NCLOB", "NUMBER", "NVARCHAR2", "OBJECT", "OPAQUE/XMLTYPE",
			"PL/SQL BOOLEAN", "PL/SQL RECORD", "PL/SQL TABLE", "RAW", "REF", "REF CURSOR", "ROWID", "TABLE",
			"TIME", "TIME WITH TIME ZONE", "TIMESTAMP", "TIMESTAMP WITH LOCAL TIME ZONE", "TIMESTAMP WITH TIME ZONE",
			"UNDEFINED", "UROWID", "VARARG", "VARCHAR2", "VARRAY", "VECTOR");

	private static Argument argument(String dataType) {
		return new Argument(1, "P", dataType, "IN", null, null, null, false);
	}

	@Test
	@DisplayName("each type Penitent carries has a JDBC type of its own")
	void carried() {
		List<String> carried = DICTIONARY_TYPES.stream().filter(type -> argument(type).isCarried()).toList();
		assertThat(carried).isNotEmpty();
		for (String type : carried) {
			Jdbc.sqlTypeOf(argument(type));
		}
	}

	@Test
	@DisplayName("a type Penitent does not carry has none, and fails as a bug of Penitent's, not as text")
	void not_carried() {
		List<String> notCarried = DICTIONARY_TYPES.stream().filter(type -> !argument(type).isCarried()).toList();
		assertThat(notCarried).containsExactlyInAnyOrder("BFILE", "MLSLABEL", "OPAQUE/XMLTYPE", "REF", "TIME",
				"TIME WITH TIME ZONE", "UNDEFINED", "VARARG", "VECTOR");
		for (String type : notCarried) {
			assertThatThrownBy(() -> Jdbc.sqlTypeOf(argument(type)))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining(type)
					.hasMessageContaining("#490");
		}
	}

	@Test
	@DisplayName("a type the dictionary may give one day is not carried for looking like one that is, and is refused")
	void a_type_by_its_name_alone() {
		for (String type : List.of("BINARY_VECTOR", "BINARY_DECIMAL", "CHAR VARYING", "NCHAR_CS", "XCLOB", "TIMESTAMP_TZ",
				"INTERVAL MINUTE", "PLS_INTEGER_ARRAY", "SQL BOOLEAN", "BOOLEAN_VECTOR", "SOME ROWID")) {
			assertThat(argument(type).isCarried()).as(type).isFalse();
			assertThat(argument(type).isNumeric()).as(type).isFalse();
		}
	}

	@Test
	@DisplayName("the texts, a ROWID and a UROWID go as VARCHAR, each named")
	void texts() {
		for (String type : List.of("VARCHAR2", "VARCHAR", "CHAR", "LONG", "ROWID", "UROWID")) {
			assertThat(Jdbc.sqlTypeOf(argument(type))).as(type).isEqualTo(java.sql.Types.VARCHAR);
		}
	}
}
