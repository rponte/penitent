package io.github.rponte.penitent.internal.metadata;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Where a block reaches into an output's placeholder with a field, an attribute or an element (#370), read from its
 * text, without a database. Oracle does not carry such a reach back: written, it comes back null or fails; read, it
 * fails. What does work stays allowed: the output whole, a method called as a statement of its own, and a field of an
 * element. Here the outputs are {@code :v} and {@code :result}; {@code :value} is an input, left to #372.
 */
class OutputReachTest {

	private static final Set<String> OUTPUTS = Set.of("v", "result");

	private static String reach(String block) {
		return OutputReach.of(block, OUTPUTS::contains).orElse(null);
	}

	@Nested
	@DisplayName("Refused, shown as written")
	class Refused {

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v.origin := 'SP'; end;",
				"begin :v.origin:='SP'; end;",
				"BEGIN :v.ORIGIN := 'SP'; END;",
				"begin\n\t:v.origin\n\t\t:= 'SP';\nend;",
				"begin select 'SP' into :v.origin from dual; end;",
				"begin select 'SP' bulk collect into :v.names from dual; end;",
				"begin fetch c into a, :v.origin; end;",
				"begin update t set a = 1 returning a into :v.origin; end;",
				"begin execute immediate 'begin :x := 1; end;' using out :v.origin; end;",
				"begin pkg.fill(:v.origin); end;",
				"begin pkg.fill(p => :v.origin); end;",
				"begin pkg.fill(1, :v.origin, 2); end;",
				"declare x varchar2(2) := :v.origin; begin null; end;",
				"begin if :v.origin = 'RJ' then null; end if; end;",
				"begin :result := :value.origin || :v.origin; end;",
				"begin x := :v.origin; end;",
				"begin x := :v.count; end;",
				"begin for i in 1..:v.count loop null; end loop; end;",
				"begin x := case when c then 1 else :v.origin end; end;",
				"begin :v.origin := :value.origin; end;" })
		@DisplayName("a field of a RECORD, or an attribute of an OBJECT, written or read")
		void a_field(String block) {
			assertThat(reach(block)).isIn(":v.origin", ":v.ORIGIN", ":v.names", ":v.count");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v.quote.uf := 'MG'; end;",
				"begin :v . quote . uf := 'MG'; end;",
				"begin :v /* a */ . /* b */ quote -- c\n . uf := 'MG'; end;",
				"begin :v.\n\tquote.\n\tuf := 'MG'; end;" })
		@DisplayName("a field of a field, however spaced, with comments in between")
		void a_nested_field(String block) {
			assertThat(reach(block)).isEqualTo(":v.quote.uf");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v.\"ORIGIN\" := 'SP'; end;",
				"begin :v . \"ORIGIN\" := 'SP'; end;" })
		@DisplayName("a quoted field")
		void a_quoted_field(String block) {
			assertThat(reach(block)).isEqualTo(":v.\"ORIGIN\"");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v.address.street := 'x'; end;",
				"begin :v.names(1) := 'x'; end;",
				"begin :v.names(1).street := 'x'; end;",
				"begin x := :v.names(1).street; end;" })
		@DisplayName("into a field, then further, as an attribute, an element or a field of one")
		void through_a_field(String block) {
			assertThat(reach(block)).isIn(":v.address.street", ":v.names(1)", ":v.names(1).street");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v(1) := 'x'; end;",
				"begin :v (1) := 'x'; end;",
				"begin select 'x' into :v(1) from dual; end;",
				"declare x varchar2(9) := :v(1); begin null; end;",
				"begin pkg.fill(:v(1)); end;",
				"begin :v(1) := null; end;" })
		@DisplayName("an element of a collection, written or read")
		void an_element(String block) {
			assertThat(reach(block)).isEqualTo(":v(1)");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v(i + 1) := 'x'; end;",
				"begin :v(f(1, 2)) := 'x'; end;",
				"begin :v(:value.n) := 'x'; end;",
				"begin :v('a)b') := 'x'; end;" })
		@DisplayName("an element at an index that is an expression, with parentheses or text of its own")
		void an_element_at_an_expression(String block) {
			assertThat(reach(block)).isIn(":v(i + 1)", ":v(f(1, 2))", ":v(:value.n)", ":v('a)b')");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v(1)(2) := 'x'; end;",
				"begin :v(1)(2); end;" })
		@DisplayName("an element of an element, even alone as a statement, which is no call")
		void an_element_of_an_element(String block) {
			assertThat(reach(block)).isEqualTo(":v(1)(2)");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :result.origin := 'SP'; end;",
				"begin :result(1) := 'x'; end;",
				"begin select 1 into :result.n from dual; end;" })
		@DisplayName(":result, the block's own output")
		void result(String block) {
			assertThat(reach(block)).isIn(":result.origin", ":result(1)", ":result.n");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin if c then x := :v.count; end if; end;",
				"begin return :v.count; end;",
				"begin x := 1; :v.origin := 'SP'; end;",
				"begin pkg.p(:v.extend); end;",
				"begin :v.extend := 1; end;" })
		@DisplayName("a method's name in an expression, or a statement that is not a call of it alone")
		void not_a_call_of_its_own(String block) {
			assertThat(reach(block)).isIn(":v.count", ":v.origin", ":v.extend");
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v.origin := 'SP'; :x(1) := 2; end;",
				"-- :v(1) := 2\nbegin :v.origin := 'SP'; end;",
				"/* :v(1) := 2 */ begin :v.origin := 'SP'; end;" })
		@DisplayName("the first reach of the code, past comments")
		void the_first(String block) {
			assertThat(reach(block)).isEqualTo(":v.origin");
		}
	}

	@Nested
	@DisplayName("Allowed")
	class Allowed {

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v := 'SP'; end;",
				"begin :v:='SP'; end;",
				"begin :v := pkg.leg_t('SP', null); end;",
				"begin select 'x' into :v from dual; end;",
				"begin select 'x' bulk collect into :v from dual; end;",
				"begin open :v for select 1 from dual; end;",
				"begin pkg.fill(:v); end;",
				"begin pkg.fill(p => :v); end;",
				"begin :result := :value; end;",
				"begin :result := 1; end;" })
		@DisplayName("the output whole")
		void whole(String block) {
			assertThat(reach(block)).isNull();
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v.extend; end;",
				"begin :v.extend(2); end;",
				"begin :v.extend(1, 2); end;",
				"begin :v.delete; end;",
				"begin :v.delete(1); end;",
				"begin :v.delete(1, 2); end;",
				"begin :v.trim; end;",
				"begin :v.trim(2); end;",
				"begin :v.set_name('x'); end;",
				"begin :v.set_name(p => 'x'); end;",
				"begin :v.names.extend; end;",
				"begin :v.address.set_name('x'); end;",
				"begin :v(1).set_name('x'); end;",
				"begin :v.extend(:value.n); end;",
				"BEGIN :v.EXTEND; END;",
				"begin\n\t:v . extend ;\nend;",
				"begin :v /* c */ . extend /* c */ ; end;",
				"begin x := 1; :v.extend; end;",
				"begin <<here>> :v.extend; end;",
				"begin if c then :v.extend; end if; end;",
				"begin if c then null; else :v.trim; end if; end;",
				"begin if c then null; elsif d then :v.trim; end if; end;",
				"begin case when c then :v.extend; end case; end;",
				"begin for i in 1..3 loop :v.extend; end loop; end;",
				"begin while c loop :v.extend; end loop; end;",
				"begin null; exception when others then :v.delete; end;",
				"declare x number; begin :v.extend; end;" })
		@DisplayName("a method called as a statement of its own: a collection's, or a member procedure, also of a field")
		void a_call_of_its_own(String block) {
			assertThat(reach(block)).isNull();
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v(1).street := 'x'; end;",
				"begin :v(1).quote.uf := 'MG'; end;",
				"begin :v (1) . street := 'x'; end;",
				"begin :v(i + 1).street := 'x'; end;",
				"begin select 'x' into :v(1).street from dual; end;",
				"begin pkg.fill(:v(1).street); end;",
				"begin :v(1).names(2) := 'x'; end;" })
		@DisplayName("a field of an element, which Oracle carries back")
		void a_field_of_an_element(String block) {
			assertThat(reach(block)).isNull();
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :result := :value.origin; end;",
				"begin :value.origin := 'SP'; :result := 1; end;",
				"begin :result := :value(1); end;",
				"begin :result := :vv.origin; end;",
				"begin :result := :v2.origin; end;",
				"begin :result := :V.origin; end;",
				"begin :result := :v_x(1); end;" })
		@DisplayName("an input's field or element, and names an output's name only begins")
		void an_input(String block) {
			assertThat(reach(block)).isNull();
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v := 1; end; -- :v.origin := 'SP'",
				"begin :v := 1; /* :v(1) := 2 */ end;",
				"begin :v := 1; /* line\n :v.origin := 'SP'\n */ end;",
				"begin :v := ':v.origin := ''SP'''; end;",
				"begin :v := q'[:v.origin := 'SP']'; end;",
				"begin :v := Q'{:v(1)}'; end;",
				"begin :v := nq'!:v.origin!'; end;",
				"begin :v := \"weird :v.origin\"; end;",
				"begin :v := 'it''s :v.origin'; end;" })
		@DisplayName("in a comment, a literal or a quoted identifier, where it is no placeholder")
		void not_code(String block) {
			assertThat(reach(block)).isNull();
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
				"begin :v := 1.5; end;",
				"begin :v := 1.5e3; end;",
				"begin for i in 1..10 loop null; end loop; :v := 1; end;",
				"begin :v := a.b.c(1).d; end;",
				"begin :v := x(1).y; end;",
				"",
				"begin null; end;" })
		@DisplayName("dots and parentheses that follow no output")
		void others(String block) {
			assertThat(reach(block)).isNull();
		}
	}
}
