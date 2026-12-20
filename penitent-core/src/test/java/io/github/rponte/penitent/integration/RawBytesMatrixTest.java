package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.json.PlsqlJson;

/**
 * A {@code RAW} and a {@code LONG RAW} take only a {@code byte[]} (#503): each Java type Penitent carries, on every
 * path of both, is refused by {@code validate} and before the call, saying to declare a {@code byte[]}; a
 * {@code byte[]} and a converter whose database type is {@code byte[]} work on all of them, and a converter to a
 * {@code String} is refused. Before, an enum and a {@code Boolean} went as their text, which Oracle read as
 * hexadecimal, {@code CAFE} as the bytes {@code 0xCAFE}, without an error; a read failed after the routine had run;
 * the others failed with the driver's or Oracle's error.
 *
 * <p>The interfaces below are one per type, each with the same methods, one per path; the test calls them by name.
 */
class RawBytesMatrixTest extends OracleIntegrationTest {

	/** The 16 bytes the fixture reads, and the UUID they spell. */
	static final byte[] SIXTEEN = HexFormat.of().parseHex("0123456789ABCDEF0123456789ABCDEF");

	static final String HEX = "0123456789ABCDEF0123456789ABCDEF";

	static final UUID ID = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");

	enum Hex {
		CAFE
	}

	/** A UUID as its 16 bytes: a converter whose database type a RAW takes. */
	public static class UuidBytes implements PlsqlConverter<UUID, byte[]> {
		@Override
		public byte[] toDatabase(UUID value) {
			return ByteBuffer.allocate(16).putLong(value.getMostSignificantBits())
					.putLong(value.getLeastSignificantBits()).array();
		}

		@Override
		public UUID fromDatabase(byte[] value) {
			ByteBuffer bytes = ByteBuffer.wrap(value);
			return new UUID(bytes.getLong(), bytes.getLong());
		}
	}

	/** A UUID as its text: a converter whose database type a RAW does not take. */
	public static class UuidText implements PlsqlConverter<UUID, String> {
		@Override
		public String toDatabase(UUID value) {
			return value.toString();
		}

		@Override
		public UUID fromDatabase(String value) {
			return UUID.fromString(value);
		}
	}

	record ObjBytes(byte[] r) {
	}

	record RowBytes(byte[] r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiBytes {
		String seen(byte[] p);

		String seenLong(byte[] p);

		byte[] give();

		byte[] giveLong();

		void outOf(PlsqlOut<byte[]> p);

		void outLong(PlsqlOut<byte[]> p);

		void inout(PlsqlOut<byte[]> p);

		void inoutLong(PlsqlOut<byte[]> p);

		String seenObj(ObjBytes o);

		ObjBytes giveObj();

		String seenList(List<byte[]> c);

		List<byte[]> giveList();

		List<byte[]> raws();

		List<byte[]> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowBytes> rows();
	}

	record ObjUuidToBytes(@PlsqlConvert(UuidBytes.class) UUID r) {
	}

	record RowUuidToBytes(@PlsqlConvert(UuidBytes.class) UUID r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiUuidToBytes {
		String seen(@PlsqlConvert(UuidBytes.class) UUID p);

		String seenLong(@PlsqlConvert(UuidBytes.class) UUID p);

		@PlsqlConvert(UuidBytes.class) UUID give();

		@PlsqlConvert(UuidBytes.class) UUID giveLong();

		void outOf(@PlsqlConvert(UuidBytes.class) PlsqlOut<UUID> p);

		void outLong(@PlsqlConvert(UuidBytes.class) PlsqlOut<UUID> p);

		void inout(@PlsqlConvert(UuidBytes.class) PlsqlOut<UUID> p);

		void inoutLong(@PlsqlConvert(UuidBytes.class) PlsqlOut<UUID> p);

		String seenObj(ObjUuidToBytes o);

		ObjUuidToBytes giveObj();

		String seenList(@PlsqlConvert(UuidBytes.class) List<UUID> c);

		@PlsqlConvert(UuidBytes.class) List<UUID> giveList();

		@PlsqlConvert(UuidBytes.class) List<UUID> raws();

		@PlsqlConvert(UuidBytes.class) List<UUID> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowUuidToBytes> rows();
	}

	record ObjUuidToText(@PlsqlConvert(UuidText.class) UUID r) {
	}

	record RowUuidToText(@PlsqlConvert(UuidText.class) UUID r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiUuidToText {
		String seen(@PlsqlConvert(UuidText.class) UUID p);

		String seenLong(@PlsqlConvert(UuidText.class) UUID p);

		@PlsqlConvert(UuidText.class) UUID give();

		@PlsqlConvert(UuidText.class) UUID giveLong();

		void outOf(@PlsqlConvert(UuidText.class) PlsqlOut<UUID> p);

		void outLong(@PlsqlConvert(UuidText.class) PlsqlOut<UUID> p);

		void inout(@PlsqlConvert(UuidText.class) PlsqlOut<UUID> p);

		void inoutLong(@PlsqlConvert(UuidText.class) PlsqlOut<UUID> p);

		String seenObj(ObjUuidToText o);

		ObjUuidToText giveObj();

		String seenList(@PlsqlConvert(UuidText.class) List<UUID> c);

		@PlsqlConvert(UuidText.class) List<UUID> giveList();

		@PlsqlConvert(UuidText.class) List<UUID> raws();

		@PlsqlConvert(UuidText.class) List<UUID> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowUuidToText> rows();
	}

	record ObjInteger(Integer r) {
	}

	record RowInteger(Integer r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiInteger {
		String seen(Integer p);

		String seenLong(Integer p);

		Integer give();

		Integer giveLong();

		void outOf(PlsqlOut<Integer> p);

		void outLong(PlsqlOut<Integer> p);

		void inout(PlsqlOut<Integer> p);

		void inoutLong(PlsqlOut<Integer> p);

		String seenObj(ObjInteger o);

		ObjInteger giveObj();

		String seenList(List<Integer> c);

		List<Integer> giveList();

		List<Integer> raws();

		List<Integer> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowInteger> rows();
	}

	record ObjPrimInt(int r) {
	}

	record RowPrimInt(int r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiPrimInt {
		String seen(int p);

		String seenLong(int p);

		int give();

		int giveLong();

		void outOf(PlsqlOut<Integer> p);

		void outLong(PlsqlOut<Integer> p);

		void inout(PlsqlOut<Integer> p);

		void inoutLong(PlsqlOut<Integer> p);

		String seenObj(ObjPrimInt o);

		ObjPrimInt giveObj();

		String seenList(List<Integer> c);

		List<Integer> giveList();

		List<Integer> raws();

		List<Integer> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowPrimInt> rows();
	}

	record ObjLong(Long r) {
	}

	record RowLong(Long r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiLong {
		String seen(Long p);

		String seenLong(Long p);

		Long give();

		Long giveLong();

		void outOf(PlsqlOut<Long> p);

		void outLong(PlsqlOut<Long> p);

		void inout(PlsqlOut<Long> p);

		void inoutLong(PlsqlOut<Long> p);

		String seenObj(ObjLong o);

		ObjLong giveObj();

		String seenList(List<Long> c);

		List<Long> giveList();

		List<Long> raws();

		List<Long> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowLong> rows();
	}

	record ObjPrimLong(long r) {
	}

	record RowPrimLong(long r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiPrimLong {
		String seen(long p);

		String seenLong(long p);

		long give();

		long giveLong();

		void outOf(PlsqlOut<Long> p);

		void outLong(PlsqlOut<Long> p);

		void inout(PlsqlOut<Long> p);

		void inoutLong(PlsqlOut<Long> p);

		String seenObj(ObjPrimLong o);

		ObjPrimLong giveObj();

		String seenList(List<Long> c);

		List<Long> giveList();

		List<Long> raws();

		List<Long> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowPrimLong> rows();
	}

	record ObjShort(Short r) {
	}

	record RowShort(Short r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiShort {
		String seen(Short p);

		String seenLong(Short p);

		Short give();

		Short giveLong();

		void outOf(PlsqlOut<Short> p);

		void outLong(PlsqlOut<Short> p);

		void inout(PlsqlOut<Short> p);

		void inoutLong(PlsqlOut<Short> p);

		String seenObj(ObjShort o);

		ObjShort giveObj();

		String seenList(List<Short> c);

		List<Short> giveList();

		List<Short> raws();

		List<Short> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowShort> rows();
	}

	record ObjByte(Byte r) {
	}

	record RowByte(Byte r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiByte {
		String seen(Byte p);

		String seenLong(Byte p);

		Byte give();

		Byte giveLong();

		void outOf(PlsqlOut<Byte> p);

		void outLong(PlsqlOut<Byte> p);

		void inout(PlsqlOut<Byte> p);

		void inoutLong(PlsqlOut<Byte> p);

		String seenObj(ObjByte o);

		ObjByte giveObj();

		String seenList(List<Byte> c);

		List<Byte> giveList();

		List<Byte> raws();

		List<Byte> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowByte> rows();
	}

	record ObjPrimByte(byte r) {
	}

	record RowPrimByte(byte r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiPrimByte {
		String seen(byte p);

		String seenLong(byte p);

		byte give();

		byte giveLong();

		void outOf(PlsqlOut<Byte> p);

		void outLong(PlsqlOut<Byte> p);

		void inout(PlsqlOut<Byte> p);

		void inoutLong(PlsqlOut<Byte> p);

		String seenObj(ObjPrimByte o);

		ObjPrimByte giveObj();

		String seenList(List<Byte> c);

		List<Byte> giveList();

		List<Byte> raws();

		List<Byte> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowPrimByte> rows();
	}

	record ObjDouble(Double r) {
	}

	record RowDouble(Double r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiDouble {
		String seen(Double p);

		String seenLong(Double p);

		Double give();

		Double giveLong();

		void outOf(PlsqlOut<Double> p);

		void outLong(PlsqlOut<Double> p);

		void inout(PlsqlOut<Double> p);

		void inoutLong(PlsqlOut<Double> p);

		String seenObj(ObjDouble o);

		ObjDouble giveObj();

		String seenList(List<Double> c);

		List<Double> giveList();

		List<Double> raws();

		List<Double> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowDouble> rows();
	}

	record ObjFloat(Float r) {
	}

	record RowFloat(Float r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiFloat {
		String seen(Float p);

		String seenLong(Float p);

		Float give();

		Float giveLong();

		void outOf(PlsqlOut<Float> p);

		void outLong(PlsqlOut<Float> p);

		void inout(PlsqlOut<Float> p);

		void inoutLong(PlsqlOut<Float> p);

		String seenObj(ObjFloat o);

		ObjFloat giveObj();

		String seenList(List<Float> c);

		List<Float> giveList();

		List<Float> raws();

		List<Float> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowFloat> rows();
	}

	record ObjBigDecimal(BigDecimal r) {
	}

	record RowBigDecimal(BigDecimal r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiBigDecimal {
		String seen(BigDecimal p);

		String seenLong(BigDecimal p);

		BigDecimal give();

		BigDecimal giveLong();

		void outOf(PlsqlOut<BigDecimal> p);

		void outLong(PlsqlOut<BigDecimal> p);

		void inout(PlsqlOut<BigDecimal> p);

		void inoutLong(PlsqlOut<BigDecimal> p);

		String seenObj(ObjBigDecimal o);

		ObjBigDecimal giveObj();

		String seenList(List<BigDecimal> c);

		List<BigDecimal> giveList();

		List<BigDecimal> raws();

		List<BigDecimal> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowBigDecimal> rows();
	}

	record ObjBigInteger(BigInteger r) {
	}

	record RowBigInteger(BigInteger r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiBigInteger {
		String seen(BigInteger p);

		String seenLong(BigInteger p);

		BigInteger give();

		BigInteger giveLong();

		void outOf(PlsqlOut<BigInteger> p);

		void outLong(PlsqlOut<BigInteger> p);

		void inout(PlsqlOut<BigInteger> p);

		void inoutLong(PlsqlOut<BigInteger> p);

		String seenObj(ObjBigInteger o);

		ObjBigInteger giveObj();

		String seenList(List<BigInteger> c);

		List<BigInteger> giveList();

		List<BigInteger> raws();

		List<BigInteger> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowBigInteger> rows();
	}

	record ObjNumber(Number r) {
	}

	record RowNumber(Number r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiNumber {
		String seen(Number p);

		String seenLong(Number p);

		Number give();

		Number giveLong();

		void outOf(PlsqlOut<Number> p);

		void outLong(PlsqlOut<Number> p);

		void inout(PlsqlOut<Number> p);

		void inoutLong(PlsqlOut<Number> p);

		String seenObj(ObjNumber o);

		ObjNumber giveObj();

		String seenList(List<Number> c);

		List<Number> giveList();

		List<Number> raws();

		List<Number> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowNumber> rows();
	}

	record ObjBoolean(Boolean r) {
	}

	record RowBoolean(Boolean r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiBoolean {
		String seen(Boolean p);

		String seenLong(Boolean p);

		Boolean give();

		Boolean giveLong();

		void outOf(PlsqlOut<Boolean> p);

		void outLong(PlsqlOut<Boolean> p);

		void inout(PlsqlOut<Boolean> p);

		void inoutLong(PlsqlOut<Boolean> p);

		String seenObj(ObjBoolean o);

		ObjBoolean giveObj();

		String seenList(List<Boolean> c);

		List<Boolean> giveList();

		List<Boolean> raws();

		List<Boolean> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowBoolean> rows();
	}

	record ObjPrimBoolean(boolean r) {
	}

	record RowPrimBoolean(boolean r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiPrimBoolean {
		String seen(boolean p);

		String seenLong(boolean p);

		boolean give();

		boolean giveLong();

		void outOf(PlsqlOut<Boolean> p);

		void outLong(PlsqlOut<Boolean> p);

		void inout(PlsqlOut<Boolean> p);

		void inoutLong(PlsqlOut<Boolean> p);

		String seenObj(ObjPrimBoolean o);

		ObjPrimBoolean giveObj();

		String seenList(List<Boolean> c);

		List<Boolean> giveList();

		List<Boolean> raws();

		List<Boolean> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowPrimBoolean> rows();
	}

	record ObjEnum(Hex r) {
	}

	record RowEnum(Hex r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiEnum {
		String seen(Hex p);

		String seenLong(Hex p);

		Hex give();

		Hex giveLong();

		void outOf(PlsqlOut<Hex> p);

		void outLong(PlsqlOut<Hex> p);

		void inout(PlsqlOut<Hex> p);

		void inoutLong(PlsqlOut<Hex> p);

		String seenObj(ObjEnum o);

		ObjEnum giveObj();

		String seenList(List<Hex> c);

		List<Hex> giveList();

		List<Hex> raws();

		List<Hex> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowEnum> rows();
	}

	record ObjUuid(UUID r) {
	}

	record RowUuid(UUID r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiUuid {
		String seen(UUID p);

		String seenLong(UUID p);

		UUID give();

		UUID giveLong();

		void outOf(PlsqlOut<UUID> p);

		void outLong(PlsqlOut<UUID> p);

		void inout(PlsqlOut<UUID> p);

		void inoutLong(PlsqlOut<UUID> p);

		String seenObj(ObjUuid o);

		ObjUuid giveObj();

		String seenList(List<UUID> c);

		List<UUID> giveList();

		List<UUID> raws();

		List<UUID> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowUuid> rows();
	}

	record ObjString(String r) {
	}

	record RowString(String r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiString {
		String seen(String p);

		String seenLong(String p);

		String give();

		String giveLong();

		void outOf(PlsqlOut<String> p);

		void outLong(PlsqlOut<String> p);

		void inout(PlsqlOut<String> p);

		void inoutLong(PlsqlOut<String> p);

		String seenObj(ObjString o);

		ObjString giveObj();

		String seenList(List<String> c);

		List<String> giveList();

		List<String> raws();

		List<String> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowString> rows();
	}

	record ObjCharSequence(CharSequence r) {
	}

	record RowCharSequence(CharSequence r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiCharSequence {
		String seen(CharSequence p);

		String seenLong(CharSequence p);

		CharSequence give();

		CharSequence giveLong();

		void outOf(PlsqlOut<CharSequence> p);

		void outLong(PlsqlOut<CharSequence> p);

		void inout(PlsqlOut<CharSequence> p);

		void inoutLong(PlsqlOut<CharSequence> p);

		String seenObj(ObjCharSequence o);

		ObjCharSequence giveObj();

		String seenList(List<CharSequence> c);

		List<CharSequence> giveList();

		List<CharSequence> raws();

		List<CharSequence> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowCharSequence> rows();
	}

	record ObjCharacter(Character r) {
	}

	record RowCharacter(Character r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiCharacter {
		String seen(Character p);

		String seenLong(Character p);

		Character give();

		Character giveLong();

		void outOf(PlsqlOut<Character> p);

		void outLong(PlsqlOut<Character> p);

		void inout(PlsqlOut<Character> p);

		void inoutLong(PlsqlOut<Character> p);

		String seenObj(ObjCharacter o);

		ObjCharacter giveObj();

		String seenList(List<Character> c);

		List<Character> giveList();

		List<Character> raws();

		List<Character> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowCharacter> rows();
	}

	record ObjPrimChar(char r) {
	}

	record RowPrimChar(char r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiPrimChar {
		String seen(char p);

		String seenLong(char p);

		char give();

		char giveLong();

		void outOf(PlsqlOut<Character> p);

		void outLong(PlsqlOut<Character> p);

		void inout(PlsqlOut<Character> p);

		void inoutLong(PlsqlOut<Character> p);

		String seenObj(ObjPrimChar o);

		ObjPrimChar giveObj();

		String seenList(List<Character> c);

		List<Character> giveList();

		List<Character> raws();

		List<Character> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowPrimChar> rows();
	}

	record ObjLocalDate(LocalDate r) {
	}

	record RowLocalDate(LocalDate r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiLocalDate {
		String seen(LocalDate p);

		String seenLong(LocalDate p);

		LocalDate give();

		LocalDate giveLong();

		void outOf(PlsqlOut<LocalDate> p);

		void outLong(PlsqlOut<LocalDate> p);

		void inout(PlsqlOut<LocalDate> p);

		void inoutLong(PlsqlOut<LocalDate> p);

		String seenObj(ObjLocalDate o);

		ObjLocalDate giveObj();

		String seenList(List<LocalDate> c);

		List<LocalDate> giveList();

		List<LocalDate> raws();

		List<LocalDate> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowLocalDate> rows();
	}

	record ObjLocalDateTime(LocalDateTime r) {
	}

	record RowLocalDateTime(LocalDateTime r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiLocalDateTime {
		String seen(LocalDateTime p);

		String seenLong(LocalDateTime p);

		LocalDateTime give();

		LocalDateTime giveLong();

		void outOf(PlsqlOut<LocalDateTime> p);

		void outLong(PlsqlOut<LocalDateTime> p);

		void inout(PlsqlOut<LocalDateTime> p);

		void inoutLong(PlsqlOut<LocalDateTime> p);

		String seenObj(ObjLocalDateTime o);

		ObjLocalDateTime giveObj();

		String seenList(List<LocalDateTime> c);

		List<LocalDateTime> giveList();

		List<LocalDateTime> raws();

		List<LocalDateTime> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowLocalDateTime> rows();
	}

	record ObjOffsetDateTime(OffsetDateTime r) {
	}

	record RowOffsetDateTime(OffsetDateTime r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiOffsetDateTime {
		String seen(OffsetDateTime p);

		String seenLong(OffsetDateTime p);

		OffsetDateTime give();

		OffsetDateTime giveLong();

		void outOf(PlsqlOut<OffsetDateTime> p);

		void outLong(PlsqlOut<OffsetDateTime> p);

		void inout(PlsqlOut<OffsetDateTime> p);

		void inoutLong(PlsqlOut<OffsetDateTime> p);

		String seenObj(ObjOffsetDateTime o);

		ObjOffsetDateTime giveObj();

		String seenList(List<OffsetDateTime> c);

		List<OffsetDateTime> giveList();

		List<OffsetDateTime> raws();

		List<OffsetDateTime> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowOffsetDateTime> rows();
	}

	record ObjZonedDateTime(ZonedDateTime r) {
	}

	record RowZonedDateTime(ZonedDateTime r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiZonedDateTime {
		String seen(ZonedDateTime p);

		String seenLong(ZonedDateTime p);

		ZonedDateTime give();

		ZonedDateTime giveLong();

		void outOf(PlsqlOut<ZonedDateTime> p);

		void outLong(PlsqlOut<ZonedDateTime> p);

		void inout(PlsqlOut<ZonedDateTime> p);

		void inoutLong(PlsqlOut<ZonedDateTime> p);

		String seenObj(ObjZonedDateTime o);

		ObjZonedDateTime giveObj();

		String seenList(List<ZonedDateTime> c);

		List<ZonedDateTime> giveList();

		List<ZonedDateTime> raws();

		List<ZonedDateTime> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowZonedDateTime> rows();
	}

	record ObjInstant(Instant r) {
	}

	record RowInstant(Instant r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiInstant {
		String seen(Instant p);

		String seenLong(Instant p);

		Instant give();

		Instant giveLong();

		void outOf(PlsqlOut<Instant> p);

		void outLong(PlsqlOut<Instant> p);

		void inout(PlsqlOut<Instant> p);

		void inoutLong(PlsqlOut<Instant> p);

		String seenObj(ObjInstant o);

		ObjInstant giveObj();

		String seenList(List<Instant> c);

		List<Instant> giveList();

		List<Instant> raws();

		List<Instant> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowInstant> rows();
	}

	record ObjUtilDate(java.util.Date r) {
	}

	record RowUtilDate(java.util.Date r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiUtilDate {
		String seen(java.util.Date p);

		String seenLong(java.util.Date p);

		java.util.Date give();

		java.util.Date giveLong();

		void outOf(PlsqlOut<java.util.Date> p);

		void outLong(PlsqlOut<java.util.Date> p);

		void inout(PlsqlOut<java.util.Date> p);

		void inoutLong(PlsqlOut<java.util.Date> p);

		String seenObj(ObjUtilDate o);

		ObjUtilDate giveObj();

		String seenList(List<java.util.Date> c);

		List<java.util.Date> giveList();

		List<java.util.Date> raws();

		List<java.util.Date> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowUtilDate> rows();
	}

	record ObjSqlDate(java.sql.Date r) {
	}

	record RowSqlDate(java.sql.Date r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiSqlDate {
		String seen(java.sql.Date p);

		String seenLong(java.sql.Date p);

		java.sql.Date give();

		java.sql.Date giveLong();

		void outOf(PlsqlOut<java.sql.Date> p);

		void outLong(PlsqlOut<java.sql.Date> p);

		void inout(PlsqlOut<java.sql.Date> p);

		void inoutLong(PlsqlOut<java.sql.Date> p);

		String seenObj(ObjSqlDate o);

		ObjSqlDate giveObj();

		String seenList(List<java.sql.Date> c);

		List<java.sql.Date> giveList();

		List<java.sql.Date> raws();

		List<java.sql.Date> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowSqlDate> rows();
	}

	record ObjTimestamp(Timestamp r) {
	}

	record RowTimestamp(Timestamp r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiTimestamp {
		String seen(Timestamp p);

		String seenLong(Timestamp p);

		Timestamp give();

		Timestamp giveLong();

		void outOf(PlsqlOut<Timestamp> p);

		void outLong(PlsqlOut<Timestamp> p);

		void inout(PlsqlOut<Timestamp> p);

		void inoutLong(PlsqlOut<Timestamp> p);

		String seenObj(ObjTimestamp o);

		ObjTimestamp giveObj();

		String seenList(List<Timestamp> c);

		List<Timestamp> giveList();

		List<Timestamp> raws();

		List<Timestamp> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowTimestamp> rows();
	}

	record ObjDuration(Duration r) {
	}

	record RowDuration(Duration r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiDuration {
		String seen(Duration p);

		String seenLong(Duration p);

		Duration give();

		Duration giveLong();

		void outOf(PlsqlOut<Duration> p);

		void outLong(PlsqlOut<Duration> p);

		void inout(PlsqlOut<Duration> p);

		void inoutLong(PlsqlOut<Duration> p);

		String seenObj(ObjDuration o);

		ObjDuration giveObj();

		String seenList(List<Duration> c);

		List<Duration> giveList();

		List<Duration> raws();

		List<Duration> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowDuration> rows();
	}

	record ObjPeriod(Period r) {
	}

	record RowPeriod(Period r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiPeriod {
		String seen(Period p);

		String seenLong(Period p);

		Period give();

		Period giveLong();

		void outOf(PlsqlOut<Period> p);

		void outLong(PlsqlOut<Period> p);

		void inout(PlsqlOut<Period> p);

		void inoutLong(PlsqlOut<Period> p);

		String seenObj(ObjPeriod o);

		ObjPeriod giveObj();

		String seenList(List<Period> c);

		List<Period> giveList();

		List<Period> raws();

		List<Period> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowPeriod> rows();
	}

	record ObjClob(Clob r) {
	}

	record RowClob(Clob r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiClob {
		String seen(Clob p);

		String seenLong(Clob p);

		Clob give();

		Clob giveLong();

		void outOf(PlsqlOut<Clob> p);

		void outLong(PlsqlOut<Clob> p);

		void inout(PlsqlOut<Clob> p);

		void inoutLong(PlsqlOut<Clob> p);

		String seenObj(ObjClob o);

		ObjClob giveObj();

		String seenList(List<Clob> c);

		List<Clob> giveList();

		List<Clob> raws();

		List<Clob> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowClob> rows();
	}

	record ObjBlob(Blob r) {
	}

	record RowBlob(Blob r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiBlob {
		String seen(Blob p);

		String seenLong(Blob p);

		Blob give();

		Blob giveLong();

		void outOf(PlsqlOut<Blob> p);

		void outLong(PlsqlOut<Blob> p);

		void inout(PlsqlOut<Blob> p);

		void inoutLong(PlsqlOut<Blob> p);

		String seenObj(ObjBlob o);

		ObjBlob giveObj();

		String seenList(List<Blob> c);

		List<Blob> giveList();

		List<Blob> raws();

		List<Blob> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowBlob> rows();
	}

	record ObjJson(PlsqlJson r) {
	}

	record RowJson(PlsqlJson r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiJson {
		String seen(PlsqlJson p);

		String seenLong(PlsqlJson p);

		PlsqlJson give();

		PlsqlJson giveLong();

		void outOf(PlsqlOut<PlsqlJson> p);

		void outLong(PlsqlOut<PlsqlJson> p);

		void inout(PlsqlOut<PlsqlJson> p);

		void inoutLong(PlsqlOut<PlsqlJson> p);

		String seenObj(ObjJson o);

		ObjJson giveObj();

		String seenList(List<PlsqlJson> c);

		List<PlsqlJson> giveList();

		List<PlsqlJson> raws();

		List<PlsqlJson> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowJson> rows();
	}

	record ObjObject(Object r) {
	}

	record RowObject(Object r) {
	}

	@PlsqlPackage("FIXTURE_RAW_BYTES")
	interface ApiObject {
		String seen(Object p);

		String seenLong(Object p);

		Object give();

		Object giveLong();

		void outOf(PlsqlOut<Object> p);

		void outLong(PlsqlOut<Object> p);

		void inout(PlsqlOut<Object> p);

		void inoutLong(PlsqlOut<Object> p);

		String seenObj(ObjObject o);

		ObjObject giveObj();

		String seenList(List<Object> c);

		List<Object> giveList();

		List<Object> raws();

		List<Object> longRaws();

		@PlsqlRoutine("RAWS")
		List<RowObject> rows();
	}

	/** A type and its interface, the value it sends, and whether a RAW takes it. */
	record Case(String name, Class<?> api, Class<?> obj, Object value, boolean takes) {
	}

	static final List<Case> CASES = List.of(
			new Case("Bytes", ApiBytes.class, ObjBytes.class, SIXTEEN, true),
			new Case("UuidToBytes", ApiUuidToBytes.class, ObjUuidToBytes.class, ID, true),
			new Case("UuidToText", ApiUuidToText.class, ObjUuidToText.class, ID, false),
			new Case("Integer", ApiInteger.class, ObjInteger.class, 42, false),
			new Case("PrimInt", ApiPrimInt.class, ObjPrimInt.class, 42, false),
			new Case("Long", ApiLong.class, ObjLong.class, 42L, false),
			new Case("PrimLong", ApiPrimLong.class, ObjPrimLong.class, 42L, false),
			new Case("Short", ApiShort.class, ObjShort.class, (short) 42, false),
			new Case("Byte", ApiByte.class, ObjByte.class, (byte) 42, false),
			new Case("PrimByte", ApiPrimByte.class, ObjPrimByte.class, (byte) 42, false),
			new Case("Double", ApiDouble.class, ObjDouble.class, 42.5, false),
			new Case("Float", ApiFloat.class, ObjFloat.class, 42.5f, false),
			new Case("BigDecimal", ApiBigDecimal.class, ObjBigDecimal.class, BigDecimal.TEN, false),
			new Case("BigInteger", ApiBigInteger.class, ObjBigInteger.class, BigInteger.TEN, false),
			new Case("Number", ApiNumber.class, ObjNumber.class, 42, false),
			new Case("Boolean", ApiBoolean.class, ObjBoolean.class, Boolean.TRUE, false),
			new Case("PrimBoolean", ApiPrimBoolean.class, ObjPrimBoolean.class, true, false),
			new Case("Enum", ApiEnum.class, ObjEnum.class, Hex.CAFE, false),
			new Case("Uuid", ApiUuid.class, ObjUuid.class, ID, false),
			new Case("String", ApiString.class, ObjString.class, "CAFE", false),
			new Case("CharSequence", ApiCharSequence.class, ObjCharSequence.class, "CAFE", false),
			new Case("Character", ApiCharacter.class, ObjCharacter.class, 'b', false),
			new Case("PrimChar", ApiPrimChar.class, ObjPrimChar.class, 'b', false),
			new Case("LocalDate", ApiLocalDate.class, ObjLocalDate.class, LocalDate.of(2026, 12, 20), false),
			new Case("LocalDateTime", ApiLocalDateTime.class, ObjLocalDateTime.class, LocalDateTime.of(2026, 12, 20, 13, 30), false),
			new Case("OffsetDateTime", ApiOffsetDateTime.class, ObjOffsetDateTime.class, OffsetDateTime.parse("2026-12-20T13:30:00-03:00"), false),
			new Case("ZonedDateTime", ApiZonedDateTime.class, ObjZonedDateTime.class, ZonedDateTime.parse("2026-12-20T13:30:00-03:00[America/Sao_Paulo]"), false),
			new Case("Instant", ApiInstant.class, ObjInstant.class, Instant.parse("2026-12-20T16:30:00Z"), false),
			new Case("UtilDate", ApiUtilDate.class, ObjUtilDate.class, new java.util.Date(0), false),
			new Case("SqlDate", ApiSqlDate.class, ObjSqlDate.class, java.sql.Date.valueOf("2026-12-20"), false),
			new Case("Timestamp", ApiTimestamp.class, ObjTimestamp.class, Timestamp.valueOf("2026-12-20 13:30:00"), false),
			new Case("Duration", ApiDuration.class, ObjDuration.class, Duration.ofSeconds(42), false),
			new Case("Period", ApiPeriod.class, ObjPeriod.class, Period.ofMonths(42), false),
			new Case("Clob", ApiClob.class, ObjClob.class, null, false),
			new Case("Blob", ApiBlob.class, ObjBlob.class, null, false),
			new Case("Json", ApiJson.class, ObjJson.class, null, false),
			new Case("Object", ApiObject.class, ObjObject.class, SIXTEEN, false));

	static final List<String> PATHS = List.of("validate", "seen", "seenLong", "give", "giveLong", "outOf", "outLong",
			"inout", "inoutLong", "seenObj", "giveObj", "seenList", "giveList", "raws", "longRaws", "rows");

	@TestFactory
	@DisplayName("a RAW and a LONG RAW take a byte[] or a converter to one, and refuse every other type, on every path")
	Stream<DynamicTest> matrix() {
		return CASES.stream().flatMap(c -> PATHS.stream().map(path -> dynamicTest(c.name() + " | " + path, () -> {
			if (c.takes()) {
				takes(c, path);
			} else {
				refuses(c, path);
			}
		})));
	}

	private void takes(Case c, String path) throws Throwable {
		if (path.equals("validate")) {
			PlsqlPackages.validate(pkg(c.api()));
			return;
		}
		Object result = call(c, path);
		if (path.startsWith("seen")) {
			assertThat(result).isEqualTo(HEX);
		} else {
			assertThat(result).isEqualTo(c.value());
		}
	}

	private void refuses(Case c, String path) {
		String raw = path.toLowerCase().contains("long") ? "LONG RAW" : "RAW";
		assertThatThrownBy(() -> {
			if (path.equals("validate")) {
				PlsqlPackages.validate(pkg(c.api()));
			} else {
				call(c, path);
			}
		}).isInstanceOf(PlsqlMappingException.class).hasMessageContainingAll(path.equals("validate") ? "RAW" : raw,
				"byte[]");
	}

	/** Calls {@code path} of the case's interface, and gives what it read: the value, or the routine's hexadecimal. */
	private Object call(Case c, String path) throws Throwable {
		Object api = pkg(c.api());
		Method method = Arrays.stream(c.api().getMethods()).filter(m -> m.getName().equals(path)).findFirst()
				.orElseThrow();
		try {
			switch (path) {
			case "seen", "seenLong":
				return method.invoke(api, c.value());
			case "outOf", "outLong": {
				PlsqlOut<Object> out = new PlsqlOut<>();
				method.invoke(api, out);
				return out.get();
			}
			case "inout", "inoutLong": {
				PlsqlOut<Object> out = PlsqlOut.of(c.value());
				method.invoke(api, out);
				return out.get();
			}
			case "seenObj":
				return method.invoke(api, c.obj().getDeclaredConstructors()[0].newInstance(c.value()));
			case "seenList":
				return method.invoke(api, Collections.singletonList(c.value()));
			case "giveObj", "rows": {
				Object read = method.invoke(api);
				Object record = read instanceof List<?> rows ? rows.get(0) : read;
				RecordComponent r = record.getClass().getRecordComponents()[0];
				return r.getAccessor().invoke(record);
			}
			case "giveList", "raws", "longRaws":
				return ((List<?>) method.invoke(api)).get(0);
			default:
				return method.invoke(api);
			}
		} catch (InvocationTargetException e) {
			throw e.getCause();
		}
	}
}
