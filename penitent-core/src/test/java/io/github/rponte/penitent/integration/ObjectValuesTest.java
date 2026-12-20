package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.List;

import org.assertj.core.api.SoftAssertions;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A Java {@code Object} where Oracle has a value (#441) is refused, by {@code validate} and before the call: it would
 * leave the Java type to the driver, which gives a {@code java.sql.Date} for a {@code DATE} at the top level and a
 * {@code LocalDateTime} in an attribute, a {@code BigDecimal} for a {@code BOOLEAN} on some versions, a driver's proxy
 * for a LOB, and would let a value with a time zone into a {@code DATE}. The refusal names the Oracle type and the Java
 * types to declare. {@code Object} inside a JSON document is another matter, and stays: see {@code JsonMapTest}.
 */
class ObjectValuesTest extends OracleIntegrationTest {

	/** Every scalar type of the fixture, as a return value, a parameter, an OUT and an IN OUT. */
	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface Scalars {
		Object echoNumber(Object p);

		String seenNumber(Object p);

		void outNumber(PlsqlOut<Object> p);

		void inoutNumber(PlsqlOut<Object> p);

		Object echoBfloat(Object p);

		String seenBfloat(Object p);

		void outBfloat(PlsqlOut<Object> p);

		void inoutBfloat(PlsqlOut<Object> p);

		Object echoBdouble(Object p);

		String seenBdouble(Object p);

		void outBdouble(PlsqlOut<Object> p);

		void inoutBdouble(PlsqlOut<Object> p);

		Object echoPls(Object p);

		String seenPls(Object p);

		void outPls(PlsqlOut<Object> p);

		void inoutPls(PlsqlOut<Object> p);

		Object echoVarchar2(Object p);

		String seenVarchar2(Object p);

		void outVarchar2(PlsqlOut<Object> p);

		void inoutVarchar2(PlsqlOut<Object> p);

		Object echoChar(Object p);

		String seenChar(Object p);

		void outChar(PlsqlOut<Object> p);

		void inoutChar(PlsqlOut<Object> p);

		Object echoNvarchar2(Object p);

		String seenNvarchar2(Object p);

		void outNvarchar2(PlsqlOut<Object> p);

		void inoutNvarchar2(PlsqlOut<Object> p);

		Object echoDate(Object p);

		String seenDate(Object p);

		void outDate(PlsqlOut<Object> p);

		void inoutDate(PlsqlOut<Object> p);

		Object echoTs(Object p);

		String seenTs(Object p);

		void outTs(PlsqlOut<Object> p);

		void inoutTs(PlsqlOut<Object> p);

		Object echoTstz(Object p);

		String seenTstz(Object p);

		void outTstz(PlsqlOut<Object> p);

		void inoutTstz(PlsqlOut<Object> p);

		Object echoTsltz(Object p);

		String seenTsltz(Object p);

		void outTsltz(PlsqlOut<Object> p);

		void inoutTsltz(PlsqlOut<Object> p);

		Object echoIym(Object p);

		String seenIym(Object p);

		void outIym(PlsqlOut<Object> p);

		void inoutIym(PlsqlOut<Object> p);

		Object echoIds(Object p);

		String seenIds(Object p);

		void outIds(PlsqlOut<Object> p);

		void inoutIds(PlsqlOut<Object> p);

		Object echoRaw(Object p);

		String seenRaw(Object p);

		void outRaw(PlsqlOut<Object> p);

		void inoutRaw(PlsqlOut<Object> p);

		Object echoClob(Object p);

		String seenClob(Object p);

		void outClob(PlsqlOut<Object> p);

		void inoutClob(PlsqlOut<Object> p);

		Object echoNclob(Object p);

		String seenNclob(Object p);

		void outNclob(PlsqlOut<Object> p);

		void inoutNclob(PlsqlOut<Object> p);

		Object echoBlob(Object p);

		String seenBlob(Object p);

		void outBlob(PlsqlOut<Object> p);

		void inoutBlob(PlsqlOut<Object> p);

		Object echoBool(Object p);

		String seenBool(Object p);

		void outBool(PlsqlOut<Object> p);

		void inoutBool(PlsqlOut<Object> p);
	}

	/** The method's suffix, the Oracle type the refusal names, and a Java type it says to declare. */
	private static final String[][] SCALARS = {
			{ "Number", "NUMBER", "BigDecimal" },
			{ "Bfloat", "BINARY_FLOAT", "Float" },
			{ "Bdouble", "BINARY_DOUBLE", "Double" },
			{ "Pls", "INTEGER", "Integer" },
			{ "Varchar2", "VARCHAR2", "String" },
			{ "Char", "CHAR", "String" },
			{ "Nvarchar2", "NVARCHAR2", "String" },
			{ "Date", "DATE", "LocalDateTime" },
			{ "Ts", "TIMESTAMP", "LocalDateTime" },
			{ "Tstz", "TIMESTAMP WITH TIME ZONE", "OffsetDateTime" },
			{ "Tsltz", "TIMESTAMP WITH LOCAL TIME ZONE", "OffsetDateTime" },
			{ "Iym", "INTERVAL YEAR", "Period" },
			{ "Ids", "INTERVAL DAY", "Duration" },
			{ "Raw", "RAW", "byte[]" },
			{ "Clob", "CLOB", "String" },
			{ "Nclob", "NCLOB", "String" },
			{ "Blob", "BLOB", "byte[]" },
			{ "Bool", "BOOLEAN", "Boolean" }
	};

	@Test
	@DisplayName("a scalar as Object is refused before the call, as a return value, a parameter, an OUT and an IN OUT,"
			+ " naming its Oracle type and the Java type to declare")
	void scalar_as_object() throws Exception {
		Scalars scalars = pkg(Scalars.class);
		SoftAssertions softly = new SoftAssertions();
		for (String[] scalar : SCALARS) {
			String suffix = scalar[0];
			String[] what = { scalar[1], scalar[2], "not Object" };
			refused(softly, "echo" + suffix, call(scalars, "echo" + suffix, "x"), what);
			refused(softly, "seen" + suffix, call(scalars, "seen" + suffix, "x"), what);
			refused(softly, "out" + suffix, call(scalars, "out" + suffix, new PlsqlOut<>()), what);
			refused(softly, "inout" + suffix, call(scalars, "inout" + suffix, PlsqlOut.of("x")), what);
		}
		softly.assertAll();
	}

	@Test
	@DisplayName("validate refuses every method that declares a scalar as Object")
	void scalar_as_object_by_validate() {
		Scalars scalars = pkg(Scalars.class);
		assertThatThrownBy(() -> PlsqlPackages.validate(scalars)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(SCALARS.length * 4 + " methods")
				.hasMessageContainingAll("echoDate(Object)", "LocalDateTime", "not Object")
				.hasMessageNotContaining("Available properties");
	}

	/** OBJV_ALL_T, every attribute declared Object. */
	record All(Object n, Object bf, Object bd, Object s, Object c, Object d, Object ts, Object tstz, Object iym,
			Object ids, Object r, Object cl, Object bl) {
	}

	/** OBJV_ALL_T, its DATE declared Object and the rest typed. */
	record OneObject(BigDecimal n, Float bf, Double bd, String s, String c, Object d, java.time.LocalDateTime ts,
			java.time.OffsetDateTime tstz, java.time.Period iym, java.time.Duration ids, byte[] r, String cl,
			byte[] bl) {
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface Attributes {
		All allValues();

		All echoAll(All p);
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface OneAttribute {
		OneObject allValues();

		OneObject echoAll(OneObject p);
	}

	@Test
	@DisplayName("an OBJECT's attribute declared Object is refused, read and sent, naming the attribute, its Oracle"
			+ " type and the Java type to declare")
	void attribute_as_object() {
		SoftAssertions softly = new SoftAssertions();
		String[] date = { "D", "DATE", "OneObject.d", "LocalDateTime", "not Object" };
		refused(softly, "one attribute, read", () -> pkg(OneAttribute.class).allValues(), date);
		refused(softly, "one attribute, sent", () -> pkg(OneAttribute.class).echoAll(new OneObject(null, null, null,
				null, null, "x", null, null, null, null, null, null, null)), date);
		refused(softly, "every attribute, read", () -> pkg(Attributes.class).allValues(), "All.n", "NUMBER",
				"not Object");
		refused(softly, "every attribute, sent", () -> pkg(Attributes.class).echoAll(new All(1, null, null, null, null,
				null, null, null, null, null, null, null, null)), "All.n", "NUMBER", "not Object");
		softly.assertAll();
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface Elements {
		List<Object> list();

		int countOf(List<Object> p);

		void outList(PlsqlOut<List<Object>> p);
	}

	@Test
	@DisplayName("a collection's element declared Object is refused, read and sent, naming the element's Oracle type"
			+ " and the List to declare")
	void element_as_object() {
		String[] what = { "OBJV_LIST_T", "VARCHAR2", "List<String>", "not List<Object>" };
		SoftAssertions softly = new SoftAssertions();
		refused(softly, "a return value", () -> pkg(Elements.class).list(), what);
		refused(softly, "a parameter", () -> pkg(Elements.class).countOf(List.of("a")), what);
		refused(softly, "an OUT", () -> pkg(Elements.class).outList(new PlsqlOut<>()), what);
		softly.assertAll();
	}

	/** A row of {@code rows_of}, its DATE column declared Object. */
	record Row(BigDecimal n, Object d) {
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface Cursors {
		List<Row> rowsOf();

		List<Object> dates();
	}

	@Test
	@DisplayName("a cursor's column declared Object is refused as the cursor opens, in a record and in a one-column"
			+ " cursor, naming the column, its Oracle type and the Java type to declare")
	void cursor_column_as_object() {
		SoftAssertions softly = new SoftAssertions();
		refused(softly, "a record's property", () -> pkg(Cursors.class).rowsOf(), "Row.d", "D", "DATE",
				"LocalDateTime", "not Object");
		refused(softly, "a one-column cursor", () -> pkg(Cursors.class).dates(), "D", "DATE", "List<LocalDateTime>",
				"not List<Object>");
		softly.assertAll();
	}

	interface ScalarBlocks {
		@PlsqlBlock("begin :result := FIXTURE_OBJECT_VALUES.echo_date(:p); end;")
		java.time.LocalDateTime echo(Object p);

		@PlsqlBlock("begin :result := sysdate; end;")
		Object now();
	}

	@Test
	@DisplayName("a block's parameter or result declared Object is refused, as the block has no Oracle type to read it"
			+ " by")
	void block_as_object() {
		SoftAssertions softly = new SoftAssertions();
		refused(softly, "a block's parameter", () -> pkg(ScalarBlocks.class).echo(java.time.LocalDateTime.now()),
				"parameter p", "Object", "declare the Java type");
		refused(softly, "a block's result", () -> pkg(ScalarBlocks.class).now(), ":result", "Object",
				"declare the Java type");
		softly.assertAll();
	}

	@PlsqlPackage("FIXTURE_OBJECT_JSON")
	interface Json {
		Object echoJson(Object p);

		void outJson(PlsqlOut<Object> p);
	}

	@Test
	@DisplayName("a JSON as Object is refused, naming the Java types a JSON value is read into")
	void json_as_object() throws Exception {
		try (var connection = DATA_SOURCE.getConnection()) {
			assumeThat(connection.getMetaData().getDatabaseMajorVersion()).as("JSON, from 21c").isGreaterThanOrEqualTo(21);
		}
		String[] what = { "JSON", "Map<String, Object>", "PlsqlJson", "not Object" };
		SoftAssertions softly = new SoftAssertions();
		refused(softly, "a return value and a parameter", () -> pkg(Json.class).echoJson("{}"), what);
		refused(softly, "an OUT", () -> pkg(Json.class).outJson(new PlsqlOut<>()), what);
		softly.assertAll();
	}

	/** A code of the application's, which a converter carries. */
	record Code(String value) {
	}

	public static class CodeToObject implements PlsqlConverter<Code, Object> {
		@Override
		public Object toDatabase(Code value) {
			return value == null ? null : value.value();
		}

		@Override
		public Code fromDatabase(Object value) {
			return value == null ? null : new Code(String.valueOf(value));
		}
	}

	public static class AnyToString implements PlsqlConverter<Object, String> {
		@Override
		public String toDatabase(Object value) {
			return value == null ? null : String.valueOf(value);
		}

		@Override
		public Object fromDatabase(String value) {
			return value;
		}
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface AnnotatedToObject {
		@PlsqlRoutine("SEEN_VARCHAR2")
		String seen(@PlsqlConvert(CodeToObject.class) Code p);
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface AnnotatedFromObject {
		@PlsqlRoutine("SEEN_VARCHAR2")
		String seen(@PlsqlConvert(AnyToString.class) Object p);
	}

	@Test
	@DisplayName("a converter whose D is Object is refused when registered and when its annotation is used: the value"
			+ " would cross as the driver takes and gives it")
	void converter_to_object() {
		SoftAssertions softly = new SoftAssertions();
		refused(softly, "a factory's", () -> PlsqlConverters.of(PlsqlConverter.ofNullable(Code.class, Object.class,
				Code::value, value -> new Code(String.valueOf(value)))), "the converter of Code", "D", "not Object");
		refused(softly, "a class's", () -> PlsqlConverters.of(new CodeToObject()), "CodeToObject", "D",
				"not Object");
		refused(softly, "an annotation's", () -> pkg(AnnotatedToObject.class).seen(new Code("x")), "CodeToObject",
				"D", "not Object");
		softly.assertAll();
	}

	@Test
	@DisplayName("a converter whose J is Object is refused when registered and when its annotation is used: the"
			+ " interface would still say nothing of the value")
	void converter_from_object() {
		SoftAssertions softly = new SoftAssertions();
		refused(softly, "a factory's", () -> PlsqlConverters.of(PlsqlConverter.ofNullable(Object.class, String.class,
				String::valueOf, value -> value)), "the converter of Object", "J", "not Object");
		refused(softly, "a class's", () -> PlsqlConverters.of(new AnyToString()), "AnyToString", "J", "not Object");
		refused(softly, "an annotation's", () -> pkg(AnnotatedFromObject.class).seen("x"), "AnyToString", "J",
				"not Object");
		softly.assertAll();
	}

	/** A type variable, which compiles to Object: a method's own, and an interface's. */
	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface TypeVariables {
		@PlsqlRoutine("ECHO_DATE")
		<T> T echoDate(java.time.LocalDateTime p);

		@PlsqlRoutine("SEEN_DATE")
		<T> String seenDate(T p);

		@PlsqlRoutine("OUT_DATE")
		<T> void outDate(PlsqlOut<T> p);

		@PlsqlRoutine("COUNT_OF")
		<T> int countOf(List<T> p);
	}

	interface Echo<T> {
		T echoNumber(T p);
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface NumberEcho extends Echo<BigDecimal> {
	}

	/** A row of {@code rows_of}, its DATE column of a type variable. */
	record GenericRow<T>(BigDecimal n, T d) {
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface GenericCursors {
		@PlsqlRoutine("ROWS_OF")
		@SuppressWarnings("rawtypes")
		List<GenericRow> rowsOf();
	}

	@Test
	@DisplayName("a type variable where Oracle has a value is refused as Object is, naming it and the type to declare")
	void type_variable() {
		SoftAssertions softly = new SoftAssertions();
		refused(softly, "a return value", () -> pkg(TypeVariables.class).echoDate(java.time.LocalDateTime.now()),
				"DATE", "LocalDateTime", "not T", "a type variable");
		refused(softly, "a parameter", () -> pkg(TypeVariables.class).seenDate(java.time.LocalDateTime.now()),
				"DATE", "LocalDateTime", "not T", "a type variable");
		refused(softly, "an element", () -> pkg(TypeVariables.class).countOf(List.of("a")), "OBJV_LIST_T",
				"List<String>", "not List<T>");
		refused(softly, "an interface's", () -> pkg(NumberEcho.class).echoNumber(BigDecimal.ONE), "NUMBER",
				"BigDecimal", "not T", "a type variable");
		refused(softly, "a cursor's column", () -> pkg(GenericCursors.class).rowsOf(), "GenericRow.d", "DATE",
				"LocalDateTime", "not T", "a type variable");
		softly.assertAll();
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface Addr {
		Object addr();
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface StreetOf {
		String streetOf(Object p);
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface OutAddr {
		void outAddr(PlsqlOut<Object> p);
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface InoutAddr {
		void inoutAddr(PlsqlOut<Object> p);
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface ListOf {
		Object list();
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface BagOf {
		Bag bag();
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface BagLabelOf {
		String bagLabelOf(Bag p);
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface CountOf {
		int countOf(Object p);
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface OutList {
		void outList(PlsqlOut<Object> p);
	}

	/** OBJV_HOLDER_T, whose OBJECT attribute is declared Object. */
	record Holder(String label, Object addr) {
	}

	/** OBJV_BAG_T, whose collection attribute is declared Object. */
	record Bag(String label, Object items) {
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface HolderOf {
		Holder holder();
	}

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface LabelOf {
		String labelOf(Holder p);
	}

	interface Blocks {
		@PlsqlBlock(value = "begin :result := FIXTURE_OBJECT_VALUES.addr; end;", resultType = "OBJV_ADDR_T")
		Object addr();

		@PlsqlBlock("begin :result := FIXTURE_OBJECT_VALUES.street_of(:p); end;")
		String streetOf(@PlsqlType("OBJV_ADDR_T") Object p);
	}

	/** As a @PlsqlBlock's refusal already says: what the Oracle type is, and what to declare instead. */
	private static final String[] OBJECT = { "OBJV_ADDR_T", "a composite type", "declare its record or JavaBean" };

	@Test
	@DisplayName("an OBJECT as Object, in every place, is refused saying it is a composite type and what to declare,"
			+ " not as a bean with no properties")
	void object_type_as_object() {
		SoftAssertions softly = new SoftAssertions();
		refused(softly, "a return value", () -> pkg(Addr.class).addr(), OBJECT);
		refused(softly, "a parameter", () -> pkg(StreetOf.class).streetOf("x"), OBJECT);
		refused(softly, "an OUT", () -> pkg(OutAddr.class).outAddr(new PlsqlOut<>()), OBJECT);
		refused(softly, "an IN OUT", () -> pkg(InoutAddr.class).inoutAddr(PlsqlOut.of("x")), OBJECT);
		refused(softly, "an attribute, read", () -> pkg(HolderOf.class).holder(), OBJECT);
		refused(softly, "an attribute, sent", () -> pkg(LabelOf.class).labelOf(new Holder("h", "x")), OBJECT);
		refused(softly, "a block's result", () -> pkg(Blocks.class).addr(), OBJECT);
		refused(softly, "a block's value", () -> pkg(Blocks.class).streetOf("x"), OBJECT);
		softly.assertAll();
	}

	@Test
	@DisplayName("a collection as Object, in every place, is refused saying it is a collection and what to declare,"
			+ " whatever the value")
	void collection_as_object() {
		String[] collection = { "OBJV_LIST_T", "is a collection", "declare List<T>" };
		SoftAssertions softly = new SoftAssertions();
		refused(softly, "a return value", () -> pkg(ListOf.class).list(), collection);
		refused(softly, "a parameter, a String", () -> pkg(CountOf.class).countOf("x"), collection);
		refused(softly, "a parameter, a List", () -> pkg(CountOf.class).countOf(List.of("a")), collection);
		refused(softly, "a parameter, an array", () -> pkg(CountOf.class).countOf(new String[] { "a" }), collection);
		refused(softly, "an OUT", () -> pkg(OutList.class).outList(new PlsqlOut<>()), collection);
		refused(softly, "an attribute, read", () -> pkg(BagOf.class).bag(), collection);
		refused(softly, "an attribute, sent", () -> pkg(BagLabelOf.class).bagLabelOf(new Bag("b", "x")),
				collection);
		softly.assertAll();
	}

	private static ThrowingCallable call(Scalars proxy, String name, Object argument) throws NoSuchMethodException {
		Method method = Scalars.class.getMethod(name, argument instanceof PlsqlOut ? PlsqlOut.class : Object.class);
		return () -> {
			try {
				method.invoke(proxy, argument);
			} catch (InvocationTargetException e) {
				throw e.getCause();
			}
		};
	}

	private static void refused(SoftAssertions softly, String where, ThrowingCallable call, String... what) {
		softly.assertThatThrownBy(call).as(where)
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContainingAll(what)
				.hasMessageNotContaining("Available properties")
				.hasMessageNotContaining("@PlsqlAttr");
	}
}
