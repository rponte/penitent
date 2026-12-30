package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A block's composite {@code :result} without {@code resultType} takes its Oracle type from {@code @PlsqlType} on its
 * class, as a parameter does, and one that nothing types is refused before the call, in {@code validate} and at the
 * first call, as a parameter is (#312). Before, the class's annotation was ignored, and both went to the database as
 * text, to fail there with {@code PLS-00382}.
 */
class BlockCompositeResultTest extends OracleIntegrationTest {

	record Address(String street, Integer num) {
	}

	@PlsqlType("ADDRESS_T")
	record TypedAddress(String street, Integer num) {
	}

	@PlsqlType("ADDRESS_T")
	public static class AddressBean {
		private String street;
		private Integer num;

		public String getStreet() {
			return street;
		}

		public void setStreet(String street) {
			this.street = street;
		}

		public Integer getNum() {
			return num;
		}

		public void setNum(Integer num) {
			this.num = num;
		}
	}

	public static class UntypedBean {
		private String street;

		public String getStreet() {
			return street;
		}

		public void setStreet(String street) {
			this.street = street;
		}
	}

	@PlsqlType("FIXTURE_COMPOSITES.MINI_ITEM")
	record MiniItem(BigDecimal id, String description, BigDecimal quantity) {
	}

	@PlsqlType("FIXTURE_BUNDLE%ROWTYPE")
	record Bundle(BigDecimal id, Address address, List<String> names, List<BigDecimal> codes) {
	}

	/** {@code ADDRESS_T} without {@code NUM}: does not fit. */
	record BadAddress(String street) {
	}

	@PlsqlType("FIXTURE_BUNDLE%ROWTYPE")
	record BadBundle(BigDecimal id, BadAddress address, List<String> names, List<BigDecimal> codes) {
	}

	@PlsqlType("address_t")
	record LowerCaseAddress(String street, Integer num) {
	}

	interface Typed {
		@PlsqlBlock("begin :result := ADDRESS_T('Street A', 1); end;")
		TypedAddress record();

		@PlsqlBlock("begin :result := null; end;")
		TypedAddress nullRecord();

		@PlsqlBlock("begin :result := ADDRESS_T('Street A', 1); end;")
		AddressBean bean();

		@PlsqlBlock("begin :result := ADDRESS_T('Street A', 1); end;")
		Optional<TypedAddress> optional();

		@PlsqlBlock("begin :result := null; end;")
		Optional<TypedAddress> emptyOptional();

		@PlsqlBlock("""
				declare r fixture_composites.mini_item;
				begin r.id := 1; r.description := 'one'; r.quantity := 2.5; :result := r; end;""")
		MiniItem packageRecord();

		@PlsqlBlock("""
				declare r fixture_bundle%rowtype;
				begin r.id := 7; r.address := ADDRESS_T('Street B', 2); r.names := NAME_LIST_T('a'); :result := r; end;""")
		Bundle rowType();

		@PlsqlBlock("begin :result := ADDRESS_T('Street A', 1); end;")
		LowerCaseAddress inLowerCase();
	}

	interface Agreeing {
		@PlsqlBlock(value = "begin :result := ADDRESS_T('Street A', 1); end;", resultType = "address_t")
		TypedAddress sameTypeInAnotherCase();
	}

	interface Disagreeing {
		@PlsqlBlock(value = "begin :result := penitent_it_core_owner.owner_address_t('Street C', 3); end;",
				resultType = "PENITENT_IT_CORE_OWNER.OWNER_ADDRESS_T")
		TypedAddress otherType();
	}

	interface Untyped {
		@PlsqlBlock("begin :result := ADDRESS_T('Street A', 1); end;")
		Address record();
	}

	interface UntypedBeanResult {
		@PlsqlBlock("begin :result := ADDRESS_T('Street A', 1); end;")
		UntypedBean bean();
	}

	interface UntypedOptional {
		@PlsqlBlock("begin :result := ADDRESS_T('Street A', 1); end;")
		Optional<Address> optional();
	}

	interface Unchanged {
		/** The element's class does not name the collection. */
		@PlsqlBlock("begin :result := ADDRESS_LIST_T(ADDRESS_T('Street A', 1)); end;")
		List<TypedAddress> listWithoutResultType();

		@PlsqlBlock("begin open :result for select 'Street A' street, 1 num from dual; end;")
		List<TypedAddress> cursor();

		@PlsqlBlock("begin :result := 'text'; end;")
		String scalar();
	}

	interface NestedDoesNotFit {
		@PlsqlBlock("declare r fixture_bundle%rowtype; begin r.id := 7; :result := r; end;")
		BadBundle rowType();
	}

	interface Parameters {
		@PlsqlBlock("begin :result := :value.street; end;")
		String typed(TypedAddress value);
	}

	@Test
	@DisplayName("a parameter takes its type from @PlsqlType on its class")
	void parameter_takes_the_class_type() {
		assertThat(pkg(Parameters.class).typed(new TypedAddress("Street A", 1))).isEqualTo("Street A");
	}

	@Test
	@DisplayName("a :result takes its type from @PlsqlType on its class too: a record, a NULL and a JavaBean")
	void result_takes_the_class_type() {
		Typed typed = pkg(Typed.class);

		assertThat(typed.record()).isEqualTo(new TypedAddress("Street A", 1));
		assertThat(typed.nullRecord()).isNull();
		AddressBean bean = typed.bean();
		assertThat(bean.getStreet()).isEqualTo("Street A");
		assertThat(bean.getNum()).isEqualTo(1);
	}

	@Test
	@DisplayName("in an Optional")
	void optional() {
		Typed typed = pkg(Typed.class);

		assertThat(typed.optional()).contains(new TypedAddress("Street A", 1));
		assertThat(typed.emptyOptional()).isEmpty();
	}

	@Test
	@DisplayName("a PACKAGE.RECORD, a TABLE%ROWTYPE and a name in lower case")
	void every_kind_of_name() {
		assumePackageTypesBound();
		Typed typed = pkg(Typed.class);

		assertThat(typed.packageRecord()).isEqualTo(new MiniItem(BigDecimal.ONE, "one", new BigDecimal("2.5")));
		Bundle bundle = typed.rowType();
		assertThat(bundle.id()).isEqualByComparingTo("7");
		assertThat(bundle.address()).isEqualTo(new Address("Street B", 2));
		assertThat(bundle.names()).containsExactly("a");
		assertThat(typed.inLowerCase()).isEqualTo(new LowerCaseAddress("Street A", 1));
	}

	@Test
	@DisplayName("and validate takes it")
	void validate_takes_the_class_type() {
		assertThatCode(() -> PlsqlPackages.validate(pkg(Typed.class))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("resultType and the class naming the same type, in another case, agree")
	void both_agree() {
		assertThat(pkg(Agreeing.class).sameTypeInAnotherCase()).isEqualTo(new TypedAddress("Street A", 1));
	}

	@Test
	@DisplayName("resultType and the class naming different types are refused before the call, naming both")
	void both_disagree() {
		assertThatThrownBy(() -> pkg(Disagreeing.class).otherType())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("ADDRESS_T")
				.hasMessageContaining("OWNER_ADDRESS_T");
	}

	@Test
	@DisplayName("a composite :result that nothing types is refused before the call, saying what to declare")
	void untyped_is_refused_at_the_call() {
		assertThatThrownBy(() -> pkg(Untyped.class).record())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result is Address, a composite")
				.hasMessageContaining("resultType")
				.hasMessageContaining("@PlsqlType");
		assertThatThrownBy(() -> pkg(UntypedBeanResult.class).bean())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result is UntypedBean, a composite");
		assertThatThrownBy(() -> pkg(UntypedOptional.class).optional())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result is Address, a composite");
	}

	@Test
	@DisplayName("and in validate")
	void untyped_is_refused_in_validate() {
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(Untyped.class)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result is Address, a composite");
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(UntypedBeanResult.class)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result is UntypedBean, a composite");
	}

	@Test
	@DisplayName("the class's nested types are checked on the first call, as resultType's are (#178)")
	void nested_checked_on_first_call() {
		assertThatThrownBy(() -> pkg(NestedDoesNotFit.class).rowType())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("NUM");
	}

	@Test
	@DisplayName("a List without resultType keeps its refusal; a cursor and a scalar are unchanged")
	void unchanged() {
		Unchanged unchanged = pkg(Unchanged.class);

		assertThatThrownBy(unchanged::listWithoutResultType)
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("declare resultType with the collection type");
		assertThat(unchanged.cursor()).containsExactly(new TypedAddress("Street A", 1));
		assertThat(unchanged.scalar()).isEqualTo("text");
	}

}
