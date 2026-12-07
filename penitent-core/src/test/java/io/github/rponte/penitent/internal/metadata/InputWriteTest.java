package io.github.rponte.penitent.internal.metadata;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Where a block writes into an input's placeholder (#372), read from its text, without a database. An input is bound
 * {@code IN} only, and each occurrence is a bind of its own: what the block writes reaches neither the caller nor a
 * later read. Only what is a write for certain is refused: an assignment, an {@code INTO} target and a {@code USING OUT}
 * bind. An input handed to a routine, or to a method called as a statement of its own, may only feed it, and is
 * allowed. Here the inputs are {@code :x}, {@code :value} and {@code :names}; {@code :o} and {@code :result} are
 * outputs, left to #370.
 */
class InputWriteTest {

	private static final Set<String> INPUTS = Set.of("x", "value", "names");

	private static String write(String block) {
		return InputWrite.of(block, INPUTS::contains).orElse(null);
	}

	@Nested
	@DisplayName("Refused, shown as written")
	class Refused {

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :x := 5; end;",
				"begin :x:=5; end;",
				"BEGIN :x := 5; END;",
				"begin\n\t:x\n\t\t:= 5;\nend;",
				"begin :x /* c */ := 5; end;",
				"begin :x -- c\n := 5; end;",
				"begin :x := :x + 1; end;",
				"begin :result := 1; :x := 5; end;",
				"begin if c then :x := 5; end if; end;" })
		@DisplayName("assigned whole")
		void assigned(String block) {
			assertThat(write(block)).isEqualTo(":x :=");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :value.origin := 'SP'; end;",
				"begin :value . origin := 'SP'; end;",
				"begin :value.quote.uf := 'MG'; end;",
				"begin :value.\"ORIGIN\" := 'SP'; end;",
				"begin :names(1) := 'z'; end;",
				"begin :names(i + 1) := 'z'; end;",
				"begin :names(1).street := 'x'; end;" })
		@DisplayName("assigned a field, an attribute or an element")
		void assigned_a_part(String block) {
			assertThat(write(block)).isIn(":value.origin :=", ":value.quote.uf :=", ":value.\"ORIGIN\" :=",
					":names(1) :=", ":names(i + 1) :=", ":names(1).street :=");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin select 5 into :x from dual; end;",
				"BEGIN SELECT 5 INTO :x FROM DUAL; END;",
				"begin select 1, 5 into v, :x from dual; end;",
				"begin select 1, 5 into v , :x from dual; end;",
				"begin select 1, 5 into r.a, :x from dual; end;",
				"begin select a into :x from t where b = :value.origin; end;",
				"declare c sys_refcursor; begin open c for select 5 from dual; fetch c into :x; end;",
				"begin insert into t (id) values (1) returning id into :x; end;",
				"begin update t set a = 1 where id = 2 returning a into :x; end;",
				"begin delete from t where id = 2 returning a into :x; end;",
				"begin execute immediate 'select 5 from dual' into :x; end;",
				"begin execute immediate 'select 5 from dual' into :x using 1; end;",
				"begin select 5 into /* here */ :x from dual; end;",
				"begin select 5\n  into\n    :x\n  from dual; end;" })
		@DisplayName("an INTO target: of a SELECT, a FETCH, a RETURNING and an EXECUTE IMMEDIATE")
		void into(String block) {
			assertThat(write(block)).isEqualTo("into :x");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin select 'z' bulk collect into :names from dual; end;",
				"begin fetch c bulk collect into :names limit 10; end;",
				"begin delete from t returning a bulk collect into :names; end;",
				"begin select 'SP' into :value.origin from dual; end;",
				"begin select 'z' into :names(1) from dual; end;" })
		@DisplayName("a BULK COLLECT INTO target, and a field or an element as a target")
		void into_a_collection_or_a_part(String block) {
			assertThat(write(block)).isIn("into :names", "into :value.origin", "into :names(1)");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin execute immediate 'begin :a := 5; end;' using out :x; end;",
				"begin execute immediate 'begin :a := 5; :b := 1; end;' using 1, out :x; end;",
				"BEGIN EXECUTE IMMEDIATE 'begin :a := 5; end;' USING OUT :x; END;" })
		@DisplayName("an OUT bind of EXECUTE IMMEDIATE")
		void using_out(String block) {
			assertThat(write(block)).isEqualTo("out :x");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :result := :x; select 5 into :x from dual; :x := 1; end;",
				"-- :value.origin := 'SP'\nbegin select 5 into :x from dual; end;" })
		@DisplayName("the first write of the code, past comments")
		void the_first(String block) {
			assertThat(write(block)).isEqualTo("into :x");
		}
	}

	@Nested
	@DisplayName("Allowed")
	class Allowed {

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :result := :x; end;",
				"begin :result := :x + 1; end;",
				"begin :result := :value.origin; end;",
				"begin :result := :names(1); end;",
				"begin :result := :names.count; end;",
				"begin if :x > 0 then null; end if; end;",
				"begin if :x = 5 then null; end if; end;",
				"begin :result := case :x when 1 then 'a' end; end;",
				"begin for i in 1..:x loop null; end loop; end;",
				"declare v number := :x; begin null; end;",
				"declare v number default :x; begin null; end;",
				"begin execute immediate :x; end;" })
		@DisplayName("read")
		void read(String block) {
			assertThat(write(block)).isNull();
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin pkg.p(:x); end;",
				"begin pkg.p(p => :x); end;",
				"begin pkg.p(1, :x); end;",
				"begin pkg.p(:value.origin); end;",
				"begin :result := pkg.f(:x); end;",
				"begin :names.extend; end;",
				"begin :names.delete(1); end;",
				"begin :value.save; end;",
				"begin :value.set_name('x'); end;" })
		@DisplayName("handed to a routine, or to a method called as a statement of its own, which it may only feed")
		void handed(String block) {
			assertThat(write(block)).isNull();
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin execute immediate 'begin pkg.p(:a); end;' using :x; end;",
				"begin execute immediate 'begin pkg.p(:a); end;' using in :x; end;",
				"begin execute immediate 'begin pkg.p(:a); end;' using in out :x; end;",
				"begin execute immediate 'begin pkg.p(:a); end;' using IN OUT :x; end;",
				"begin execute immediate 'select a from t where b = :b' into v using :x; end;",
				"begin execute immediate 'q' using out :o; end;" })
		@DisplayName("an IN or IN OUT bind of EXECUTE IMMEDIATE, which feeds the statement, and an output's OUT")
		void using(String block) {
			assertThat(write(block)).isNull();
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin select a into v from t where id = :x; end;",
				"begin select :x into v from dual; end;",
				"begin select a, b into v, w from t where id = :x; end;",
				"begin select a into v from t where b in (select :x from dual); end;",
				"begin insert into t values (:x); end;",
				"begin insert into t (a, b) values (:x, 1); end;",
				"begin insert into t select :x from dual; end;",
				"begin insert into s.t (a) values (:x); end;",
				"begin insert all into t values (:x) into u values (:x) select 1 from dual; end;",
				"begin merge into t using (select :x a from dual) s on (t.a = s.a) when matched then update set b = 1; end;",
				"begin update t set a = :x where id = 1 returning a into v; end;",
				"begin fetch c into v; :result := :x; end;",
				"begin execute immediate 'q' into v using :x; end;",
				"begin select 5 into :o from dual; end;",
				"begin select 5 bulk collect into :result from dual; end;" })
		@DisplayName("an input elsewhere in a statement with INTO, and an output as the target")
		void into_elsewhere(String block) {
			assertThat(write(block)).isNull();
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :o := 5; end;",
				"begin :result := 5; end;",
				"begin :o.origin := 'SP'; end;",
				"begin :xx := 5; end;",
				"begin :X := 5; end;",
				"begin :x2 := 5; end;" })
		@DisplayName("an output, and names an input's name only begins")
		void not_an_input(String block) {
			assertThat(write(block)).isNull();
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :result := :x; end; -- :x := 5",
				"begin :result := :x; /* select 5 into :x from dual */ end;",
				"begin :result := ':x := 5'; end;",
				"begin :result := q'[select 5 into :x from dual]'; end;",
				"begin :result := 'it''s :x := 5'; end;",
				"begin :result := \":x\"; end;",
				"begin execute immediate 'begin :x := 5; end;' using :x; end;",
				"begin execute immediate 'select 5 into :x from dual'; end;" })
		@DisplayName("in a comment, a literal or a quoted identifier, the dynamic statement's own placeholders too")
		void not_code(String block) {
			assertThat(write(block)).isNull();
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"",
				"begin null; end;",
				"declare v number; begin v := 5; :result := v; end;",
				"declare r t%rowtype; begin select * into r from t where id = :x; :result := r.a; end;" })
		@DisplayName("a variable of the block written, the way out")
		void a_variable(String block) {
			assertThat(write(block)).isNull();
		}
	}
}
