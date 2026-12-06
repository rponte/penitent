package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * {@code validate} checks the Oracle types a block names, its {@code resultType} and its {@code @PlsqlType}, on the
 * parameter or on a class, as the block's first call does, and refuses what does not fit with the same message (#338).
 * Before, a block's {@code validate} read no dictionary: a name that did not exist, or a type that did not fit its Java
 * type, passed, and surfaced on the first call. Some did not surface even then, but with the first value, or never:
 * a composite read into an {@code Optional} was not checked all the way down, and a composite or a collection on a Java
 * type of the other kind passed while the value was {@code null}.
 *
 * <p>Each block raises if it runs: every case here is refused before.
 */
class BlockValidateTypesTest extends OracleIntegrationTest {

	private static final String RAN = "begin raise_application_error(-20001, 'the block ran'); ";

	record Address(String street, Integer num) {
	}

	/** {@code ADDRESS_T} without {@code NUM}: does not fit. */
	record BadAddress(String street) {
	}

	@PlsqlType("NO_SUCH_T")
	record WrongNamed(String street, Integer num) {
	}

	@PlsqlType("ADDRESS_T")
	record TypedAddress(String street, Integer num) {
	}

	record Code(String value) {
	}

	public static class CodeConverter implements PlsqlConverter<Code, String> {
		@Override
		public String toDatabase(Code value) {
			return value == null ? null : value.value();
		}

		@Override
		public Code fromDatabase(String value) {
			return value == null ? null : new Code(value);
		}
	}

	interface ConvertedElementsSent {
		@PlsqlBlock(RAN + "if :codes is null then null; end if; end;")
		void send(@PlsqlType("NAME_LIST_T") @PlsqlConvert(CodeConverter.class) List<Code> codes);
	}

	interface ConvertedElementsRead {
		@PlsqlBlock(value = RAN + ":result := null; end;", resultType = "NAME_LIST_T")
		@PlsqlConvert(CodeConverter.class)
		List<Code> read();
	}

	interface WrongResultType {
		@PlsqlBlock(value = RAN + ":result := null; end;", resultType = "NO_SUCH_T")
		Address read();
	}

	interface WrongParameterType {
		@PlsqlBlock(RAN + "if :a is null then null; end if; end;")
		void send(@PlsqlType("NO_SUCH_T") Address a);
	}

	interface WrongParameterClassType {
		@PlsqlBlock(RAN + "if :a is null then null; end if; end;")
		void send(WrongNamed a);
	}

	interface WrongResultClassType {
		@PlsqlBlock(RAN + ":result := null; end;")
		WrongNamed read();
	}

	interface CompositeReadAsList {
		@PlsqlBlock(value = RAN + ":result := null; end;", resultType = "ADDRESS_T")
		List<Address> read();
	}

	interface CollectionReadAsRecord {
		@PlsqlBlock(value = RAN + ":result := null; end;", resultType = "ADDRESS_LIST_T")
		Address read();
	}

	interface CompositeReadAsText {
		@PlsqlBlock(value = RAN + ":result := null; end;", resultType = "ADDRESS_T")
		String read();
	}

	interface NestedReadFlat {
		@PlsqlBlock(value = RAN + ":result := null; end;", resultType = "MATRIX_T")
		List<String> read();
	}

	interface ScalarsReadAsRecords {
		@PlsqlBlock(value = RAN + ":result := null; end;", resultType = "NAME_LIST_T")
		List<Address> read();
	}

	interface RecordsReadAsText {
		@PlsqlBlock(value = RAN + ":result := null; end;", resultType = "ADDRESS_LIST_T")
		List<String> read();
	}

	interface OptionalThatDoesNotFit {
		@PlsqlBlock(value = RAN + ":result := null; end;", resultType = "ADDRESS_T")
		Optional<BadAddress> read();
	}

	interface CompositeSentAsList {
		@PlsqlBlock(RAN + "if :a is null then null; end if; end;")
		void send(@PlsqlType("ADDRESS_T") List<Address> a);
	}

	interface CompositeSentAsText {
		@PlsqlBlock(RAN + "if :a is null then null; end if; end;")
		void send(@PlsqlType("ADDRESS_T") String a);
	}

	interface CollectionSentAsRecord {
		@PlsqlBlock(RAN + "if :a is null then null; end if; end;")
		void send(@PlsqlType("NAME_LIST_T") Address a);
	}

	interface NestedSentFlat {
		@PlsqlBlock(RAN + "if :a is null then null; end if; end;")
		void send(@PlsqlType("MATRIX_T") List<String> a);
	}

	interface ScalarsSentAsRecords {
		@PlsqlBlock(RAN + "if :a is null then null; end if; end;")
		void send(@PlsqlType("NAME_LIST_T") List<Address> a);
	}

	interface ListWithoutType {
		@PlsqlBlock(RAN + "if :a is null then null; end if; end;")
		void send(List<String> a);
	}

	interface Fitting {
		@PlsqlBlock(value = "begin :result := ADDRESS_T('Street A', 1); end;", resultType = "ADDRESS_T")
		Address read();

		@PlsqlBlock("begin :result := :a.street; end;")
		String send(TypedAddress a);

		@PlsqlBlock(value = "begin :result := :names; end;", resultType = "NAME_LIST_T")
		List<String> names(@PlsqlType("NAME_LIST_T") List<String> names);

		@PlsqlBlock(value = "begin :result := ADDRESS_T('Street A', 1); end;", resultType = "address_t")
		Optional<Address> optional();

		@PlsqlBlock(value = "begin :result := MATRIX_T(NAME_LIST_T('a')); end;", resultType = "MATRIX_T")
		List<List<String>> matrix();
	}

	/**
	 * The message of {@code validate} and of the first call, which are the same but for how they name the method: the
	 * interface's full name, in {@code validate}, which reports a whole interface.
	 */
	private static <T> String refusedAlike(Class<T> type, Consumer<T> firstCall) {
		PlsqlMappingException validated = catchThrowableOfType(PlsqlMappingException.class,
				() -> PlsqlPackages.validate(PlsqlPackages.create(type, DATA_SOURCE)));
		PlsqlMappingException called = catchThrowableOfType(PlsqlMappingException.class,
				() -> firstCall.accept(PlsqlPackages.create(type, DATA_SOURCE)));
		assertThat(validated).as("validate").isNotNull();
		assertThat(called).as("the first call").isNotNull();
		assertThat(called).hasMessageNotContaining("the block ran");
		assertThat(validated.getMessage()).isEqualTo(type.getName() + "." + called.getMessage());
		return called.getMessage();
	}

	@Test
	@DisplayName("a resultType that does not exist: refused by validate, as on the first call")
	void wrong_result_type() {
		assertThat(refusedAlike(WrongResultType.class, WrongResultType::read)).contains("NO_SUCH_T");
	}

	@Test
	@DisplayName("a @PlsqlType on a parameter that does not exist")
	void wrong_parameter_type() {
		assertThat(refusedAlike(WrongParameterType.class, b -> b.send(null))).contains("NO_SUCH_T");
	}

	@Test
	@DisplayName("a @PlsqlType on a parameter's class that does not exist")
	void wrong_parameter_class_type() {
		assertThat(refusedAlike(WrongParameterClassType.class, b -> b.send(null))).contains("NO_SUCH_T");
	}

	@Test
	@DisplayName("a @PlsqlType on :result's class that does not exist")
	void wrong_result_class_type() {
		assertThat(refusedAlike(WrongResultClassType.class, WrongResultClassType::read)).contains("NO_SUCH_T");
	}

	@Test
	@DisplayName("a composite resultType read into a List")
	void composite_read_as_list() {
		assertThat(refusedAlike(CompositeReadAsList.class, CompositeReadAsList::read))
				.contains("resultType ADDRESS_T is a composite type; declare its record or JavaBean, not List");
	}

	@Test
	@DisplayName("a collection resultType read into a record")
	void collection_read_as_record() {
		assertThat(refusedAlike(CollectionReadAsRecord.class, CollectionReadAsRecord::read))
				.contains("collection; declare List<T>, not Address");
	}

	@Test
	@DisplayName("a composite resultType read into a String, which was refused naming a String's properties")
	void composite_read_as_text() {
		assertThat(refusedAlike(CompositeReadAsText.class, CompositeReadAsText::read))
				.contains("resultType ADDRESS_T is a composite type; declare its record or JavaBean, not String")
				.doesNotContain("BLANK");
	}

	@Test
	@DisplayName("a collection of collections read into a List of String")
	void nested_read_flat() {
		assertThat(refusedAlike(NestedReadFlat.class, NestedReadFlat::read)).contains("holds collections");
	}

	@Test
	@DisplayName("a collection of scalars read into a List of records, which passed")
	void scalars_read_as_records() {
		assertThat(refusedAlike(ScalarsReadAsRecords.class, ScalarsReadAsRecords::read))
				.contains("NAME_LIST_T holds VARCHAR2, not composites, so its Java element cannot be")
				.contains("Address");
	}

	@Test
	@DisplayName("a collection of composites read into a List of String, which passed")
	void records_read_as_text() {
		assertThat(refusedAlike(RecordsReadAsText.class, RecordsReadAsText::read))
				.contains("ADDRESS_LIST_T holds ADDRESS_T, so its Java element must be its record or JavaBean, not"
						+ " java.lang.String");
	}

	@Test
	@DisplayName("a composite read into an Optional of a class that does not fit, which passed while it was null")
	void optional_that_does_not_fit() {
		assertThat(refusedAlike(OptionalThatDoesNotFit.class, OptionalThatDoesNotFit::read))
				.contains("BadAddress does not cover attribute(s) of");
	}

	@Test
	@DisplayName("a composite @PlsqlType on a List parameter")
	void composite_sent_as_list() {
		assertThat(refusedAlike(CompositeSentAsList.class, b -> b.send(null)))
				.contains("parameter a is declared as ADDRESS_T, a composite type, but is a List");
	}

	@Test
	@DisplayName("a composite @PlsqlType on a String parameter, which passed while it was null")
	void composite_sent_as_text() {
		assertThat(refusedAlike(CompositeSentAsText.class, b -> b.send(null)))
				.contains("parameter a is declared as ADDRESS_T, a composite type, but is a String; declare its record"
						+ " or JavaBean");
	}

	@Test
	@DisplayName("a collection @PlsqlType on a record parameter, which passed while it was null")
	void collection_sent_as_record() {
		assertThat(refusedAlike(CollectionSentAsRecord.class, b -> b.send(null)))
				.contains("parameter a is declared as")
				.contains("NAME_LIST_T, a collection, but is an Address; declare a List");
	}

	@Test
	@DisplayName("a collection of collections @PlsqlType on a List of String")
	void nested_sent_flat() {
		assertThat(refusedAlike(NestedSentFlat.class, b -> b.send(null))).contains("holds collections");
	}

	@Test
	@DisplayName("a collection of scalars @PlsqlType on a List of records, which passed while it was null")
	void scalars_sent_as_records() {
		assertThat(refusedAlike(ScalarsSentAsRecords.class, b -> b.send(null)))
				.contains("NAME_LIST_T holds VARCHAR2, not composites, so its Java element cannot be");
	}

	@Test
	@DisplayName("a List parameter without @PlsqlType")
	void list_without_type() {
		assertThat(refusedAlike(ListWithoutType.class, b -> b.send(null)))
				.contains("parameter a is a List; in a block, declare its Oracle type with @PlsqlType");
	}

	@Test
	@DisplayName("a converter of a collection's elements, sent, which a block does not apply")
	void converted_elements_sent() {
		assertThat(refusedAlike(ConvertedElementsSent.class, b -> b.send(null)))
				.contains("in a block, a converter only applies to a scalar value");
	}

	@Test
	@DisplayName("a converter of a collection's elements, read")
	void converted_elements_read() {
		assertThat(refusedAlike(ConvertedElementsRead.class, ConvertedElementsRead::read))
				.contains("in a block, a converter only applies to a scalar value");
	}

	@Test
	@DisplayName("what fits passes validate, and then works")
	void fitting() {
		Fitting blocks = PlsqlPackages.create(Fitting.class, DATA_SOURCE);
		assertThatCode(() -> PlsqlPackages.validate(blocks)).doesNotThrowAnyException();

		assertThat(blocks.read()).isEqualTo(new Address("Street A", 1));
		assertThat(blocks.send(new TypedAddress("Street B", 2))).isEqualTo("Street B");
		assertThat(blocks.names(List.of("a", "b"))).containsExactly("a", "b");
		assertThat(blocks.optional()).contains(new Address("Street A", 1));
		assertThat(blocks.matrix()).containsExactly(List.of("a"));
	}
}
