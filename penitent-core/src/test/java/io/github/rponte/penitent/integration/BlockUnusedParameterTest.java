package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlParam;
import io.github.rponte.penitent.PlsqlTransient;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A block's parameter that no placeholder uses is refused, by {@code validate} and before the first call alike, as a
 * placeholder that matches no parameter is (#352). Before, its value was left out of the call without a word: a
 * placeholder forgotten, or written only in a comment or a literal, which the library rightly does not count as one.
 * {@link PlsqlTransient} on the parameter says it is meant to reach nothing, as when the block does not use it yet.
 *
 * <p>Each block raises if it runs: every refusal here comes before.
 */
class BlockUnusedParameterTest extends OracleIntegrationTest {

	private static final String RAN = "begin raise_application_error(-20001, 'the block ran'); ";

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

	interface Unused {
		@PlsqlBlock(RAN + "if :id is null then null; end if; end;")
		void rename(Long id, String reason);
	}

	interface SeveralUnused {
		@PlsqlBlock(RAN + "if :id is null then null; end if; end;")
		void rename(Long id, String reason, String note);
	}

	interface NoPlaceholder {
		@PlsqlBlock(RAN + "end;")
		void touch(Long id);
	}

	interface OnlyInComment {
		@PlsqlBlock(RAN + "if :id is null then null; end if; -- :reason\nend;")
		void rename(Long id, String reason);
	}

	interface OnlyInLiteral {
		@PlsqlBlock(RAN + "if :id is null then dbms_output.put_line('no :reason'); end if; end;")
		void rename(Long id, String reason);
	}

	interface OnlyAsResult {
		@PlsqlBlock(RAN + ":result := 1; end;")
		int read(String reason);
	}

	interface Misspelled {
		@PlsqlBlock(RAN + "if :id is null or :resaon is null then null; end if; end;")
		void rename(Long id, String reason);
	}

	interface TransientUsed {
		@PlsqlBlock(RAN + "if :id is null or :reason is null then null; end if; end;")
		void rename(Long id, @PlsqlTransient String reason);
	}

	interface TransientNamed {
		@PlsqlBlock(RAN + "if :id is null then null; end if; end;")
		void rename(Long id, @PlsqlTransient @PlsqlParam("reason") String reason);
	}

	interface TransientTyped {
		@PlsqlBlock(RAN + "if :id is null then null; end if; end;")
		void rename(Long id, @PlsqlTransient @PlsqlType("ADDRESS_T") Object reason);
	}

	interface TransientConverted {
		@PlsqlBlock(RAN + "if :id is null then null; end if; end;")
		void rename(Long id, @PlsqlTransient @PlsqlConvert(CodeConverter.class) Code reason);
	}

	@PlsqlPackage("FIXTURE_SCALARS")
	interface TransientInRoutine {
		void register(Long id, String description, @PlsqlTransient String reason);
	}

	interface Fitting {
		/** Not used yet, and of a type the block could not take: it reaches nothing, so nothing checks it. */
		@PlsqlBlock("begin :result := :id * 2; end;")
		long doubled(Long id, @PlsqlTransient Map<String, Object> reason);

		@PlsqlBlock("begin :result := :code || '!'; end;")
		String shout(@PlsqlParam("code") String value, @PlsqlTransient String reason);
	}

	/**
	 * Refused by {@code validate} and by the first call with the same message, the type's name ahead in
	 * {@code validate}'s, and the block never ran.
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
	@DisplayName("a parameter no placeholder uses is refused, naming it, the placeholders and the ways out")
	void unused() {
		assertThat(refusedAlike(Unused.class, b -> b.rename(1L, "typo")))
				.contains("parameter reason matches no placeholder of the block, which has [:id]")
				.contains("use it, as :reason, remove it, or mark it @PlsqlTransient");
	}

	@Test
	@DisplayName("several unused parameters are named together")
	void several_unused() {
		assertThat(refusedAlike(SeveralUnused.class, b -> b.rename(1L, "typo", "n")))
				.contains("parameters reason, note match no placeholder of the block, which has [:id]");
	}

	@Test
	@DisplayName("a block without placeholders and a method with a parameter")
	void no_placeholder() {
		assertThat(refusedAlike(NoPlaceholder.class, b -> b.touch(1L)))
				.contains("parameter id matches no placeholder of the block, which has none");
	}

	@Test
	@DisplayName("a placeholder only in a comment is not one")
	void only_in_comment() {
		assertThat(refusedAlike(OnlyInComment.class, b -> b.rename(1L, "typo")))
				.contains("parameter reason matches no placeholder");
	}

	@Test
	@DisplayName("a placeholder only in a literal is not one")
	void only_in_literal() {
		assertThat(refusedAlike(OnlyInLiteral.class, b -> b.rename(1L, "typo")))
				.contains("parameter reason matches no placeholder");
	}

	@Test
	@DisplayName(":result is not a parameter's placeholder")
	void only_as_result() {
		assertThat(refusedAlike(OnlyAsResult.class, b -> b.read("x")))
				.contains("parameter reason matches no placeholder of the block, which has none");
	}

	@Test
	@DisplayName("a misspelled placeholder is still refused as one that matches no parameter, which says more")
	void misspelled() {
		assertThat(refusedAlike(Misspelled.class, b -> b.rename(1L, "typo")))
				.contains("the block uses [resaon], which matches no parameter");
	}

	@Test
	@DisplayName("@PlsqlTransient on a parameter the block uses")
	void transient_used() {
		assertThat(refusedAlike(TransientUsed.class, b -> b.rename(1L, "x")))
				.contains("parameter reason is @PlsqlTransient, which leaves it out of the block, but the block uses"
						+ " it as :reason; remove the mark, or the placeholder");
	}

	@Test
	@DisplayName("@PlsqlTransient with @PlsqlParam, which would name nothing")
	void transient_named() {
		assertThat(refusedAlike(TransientNamed.class, b -> b.rename(1L, "x")))
				.contains("parameter reason is @PlsqlTransient, which leaves it out of the block, and @PlsqlParam,"
						+ " which only a parameter that reaches it uses: keep one");
	}

	@Test
	@DisplayName("@PlsqlTransient with @PlsqlType")
	void transient_typed() {
		assertThat(refusedAlike(TransientTyped.class, b -> b.rename(1L, null)))
				.contains("is @PlsqlTransient, which leaves it out of the block, and @PlsqlType");
	}

	@Test
	@DisplayName("@PlsqlTransient with @PlsqlConvert")
	void transient_converted() {
		assertThat(refusedAlike(TransientConverted.class, b -> b.rename(1L, null)))
				.contains("is @PlsqlTransient, which leaves it out of the block, and @PlsqlConvert");
	}

	@Test
	@DisplayName("@PlsqlTransient on a routine's parameter: a routine's call passes them all")
	void transient_in_routine() {
		assertThat(refusedAlike(TransientInRoutine.class, r -> r.register(1L, "x", "y")))
				.contains("parameter reason is @PlsqlTransient, which only a @PlsqlBlock method takes");
	}

	@Test
	@DisplayName("a @PlsqlTransient parameter passes validate, is not checked, and reaches nothing")
	void fitting() {
		Fitting blocks = PlsqlPackages.create(Fitting.class, DATA_SOURCE);
		assertThatCode(() -> PlsqlPackages.validate(blocks)).doesNotThrowAnyException();

		assertThat(blocks.doubled(21L, Map.of("a", 1))).isEqualTo(42L);
		assertThat(blocks.shout("hey", "ignored")).isEqualTo("hey!");
	}
}
