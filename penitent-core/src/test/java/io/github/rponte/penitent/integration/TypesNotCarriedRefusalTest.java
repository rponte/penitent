package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.Statement;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingSupplier;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A type Penitent does not carry, {@code BFILE}, a {@code REF} or a {@code VECTOR}, as a routine's parameter or return
 * value (#490): refused before the call and by {@code validate}, naming it and a way out. Before, it was bound as text,
 * the default of every type the binding did not name, and failed at the database with {@code PLS-00306} or
 * {@code PLS-00382}.
 */
class TypesNotCarriedRefusalTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_NOT_CARRIED")
	interface NotCarried {
		String nameOf(String file);

		void fileOut(PlsqlOut<String> file);

		void fileInOut(PlsqlOut<String> file);

		String file();

		@PlsqlRoutine("FILE")
		byte[] fileBytes();

		Integer nOf(String ref);

		String refTo();
	}

	@PlsqlPackage("FIXTURE_NOT_CARRIED")
	interface Omitted {
		String fileByDefault(int a);
	}

	interface WaysOut {
		@PlsqlBlock("begin :result := fixture_not_carried.name_of(BFILENAME(:dir, :name)); end;")
		String nameOf(String dir, String name);

		@PlsqlBlock("""
				declare r REF fixture_not_carried_t;
				begin select REF(t) into r from fixture_not_carried_tab t where t.n = :n;
				:result := fixture_not_carried.n_of(r); end;""")
		Integer nOf(int n);
	}

	private final NotCarried notCarried = pkg(NotCarried.class);

	private static PlsqlMappingException refusal(ThrowingSupplier<?> call) {
		Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(call::get);
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class);
		assertThat(thrown).hasMessageContaining("which Penitent does not carry").hasMessageNotContaining("PLS-");
		return (PlsqlMappingException) thrown;
	}

	@Test
	@DisplayName("a BFILE, IN, null, OUT, IN OUT and returned, whatever the Java type")
	void bfile() {
		assertThat(refusal(() -> notCarried.nameOf("a.txt"))).hasMessageContaining("P_FILE").hasMessageContaining("BFILE")
				.hasMessageContaining("BFILENAME(");
		assertThat(refusal(() -> notCarried.nameOf(null))).hasMessageContaining("P_FILE");
		PlsqlOut<String> out = PlsqlOut.of("kept");
		assertThat(refusal(() -> {
			notCarried.fileOut(out);
			return null;
		})).hasMessageContaining("P_FILE");
		assertThat(refusal(() -> {
			notCarried.fileInOut(out);
			return null;
		})).hasMessageContaining("P_FILE");
		assertThat(out.get()).isEqualTo("kept");
		assertThat(refusal(notCarried::file)).hasMessageContaining("return value").hasMessageContaining("BFILE");
		assertThat(refusal(notCarried::fileBytes)).hasMessageContaining("return value");
	}

	@Test
	@DisplayName("a REF, IN and returned")
	void ref() {
		assertThat(refusal(() -> notCarried.nOf("x"))).hasMessageContaining("P_REF").hasMessageContaining("REF")
				.hasMessageContaining("DEREF");
		assertThat(refusal(notCarried::refTo)).hasMessageContaining("return value").hasMessageContaining("REF");
	}

	@Test
	@DisplayName("validate refuses each method")
	void validated() {
		assertThatThrownBy(() -> PlsqlPackages.validate(notCarried))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("7 methods");
	}

	@Test
	@DisplayName("an omitted parameter of such a type, with DEFAULT, is not bound, and the call runs")
	void omitted() {
		Omitted omitted = pkg(Omitted.class);
		assertThat(omitted.fileByDefault(5)).isEqualTo("5 no file");
		PlsqlPackages.validate(omitted);
	}

	@Test
	@DisplayName("the ways out the refusals name work")
	void ways_out() {
		WaysOut waysOut = pkg(WaysOut.class);
		assertThat(waysOut.nameOf("DATA_PUMP_DIR", "a.txt")).isEqualTo("DATA_PUMP_DIR/a.txt");
		assertThat(waysOut.nOf(7)).isEqualTo(7);
	}

	@Nested
	@DisplayName("A VECTOR, from 23ai on")
	class Vector {

		@PlsqlPackage("FIXTURE_VECTOR")
		interface Vectors {
			String textOf(String v);

			void vectorOut(PlsqlOut<String> v);

			String aVector();
		}

		interface VectorWaysOut {
			@PlsqlBlock("begin :result := fixture_vector.text_of(TO_VECTOR(:v)); end;")
			String textOf(String v);

			@PlsqlBlock("begin :result := FROM_VECTOR(fixture_vector.a_vector()); end;")
			String vector();
		}

		@BeforeAll
		static void create() throws Exception {
			if (DATABASE_MAJOR_VERSION < 23) {
				return;
			}
			try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
				s.execute("""
						create or replace package fixture_vector as
						  function text_of(v vector) return varchar2;
						  procedure vector_out(v out vector);
						  function a_vector return vector;
						end;""");
				s.execute("""
						create or replace package body fixture_vector as
						  function text_of(v vector) return varchar2 is begin return from_vector(v); end;
						  procedure vector_out(v out vector) is begin v := to_vector('[1,2]'); end;
						  function a_vector return vector is begin return to_vector('[1,2,3]'); end;
						end;""");
			}
		}

		@Test
		@DisplayName("IN, OUT and returned, refused naming TO_VECTOR and FROM_VECTOR; the ways out work")
		void refused() {
			assumeTrue(DATABASE_MAJOR_VERSION >= 23, "VECTOR exists only from Oracle 23ai on");
			Vectors vectors = pkg(Vectors.class);
			assertThat(refusal(() -> vectors.textOf("[1,2]"))).hasMessageContaining("V").hasMessageContaining("VECTOR")
					.hasMessageContaining("TO_VECTOR(").hasMessageContaining("FROM_VECTOR(");
			assertThat(refusal(() -> {
				vectors.vectorOut(new PlsqlOut<>());
				return null;
			})).hasMessageContaining("VECTOR");
			assertThat(refusal(vectors::aVector)).hasMessageContaining("return value").hasMessageContaining("VECTOR");
			VectorWaysOut waysOut = pkg(VectorWaysOut.class);
			assertThat(waysOut.textOf("[1,2]")).isEqualTo("[1.0E+000,2.0E+000]");
			assertThat(waysOut.vector()).isEqualTo("[1.0E+000,2.0E+000,3.0E+000]");
		}
	}
}
