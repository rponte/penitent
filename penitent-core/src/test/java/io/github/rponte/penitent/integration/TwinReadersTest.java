package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlAttr;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlTransient;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A JavaBean whose property has two readers, {@code isActive()} and {@code getActive()} (#198), as Hibernate treats
 * them: the reader marked {@code @PlsqlTransient} is left out, and the other one maps the property; with both marked,
 * or the mark on the field or on the setter, the whole property is the application's own; with none, refused, since
 * the two may answer differently. {@code ACTIVE} is a {@code VARCHAR2(1)}, {@code Y} and {@code N} by default.
 */
class TwinReadersTest extends OracleIntegrationTest {

	/** {@code isActive()} left out: the {@code Boolean} of {@code getActive()} maps, {@code null} included. */
	public static class MarkedIs {
		private Boolean active;

		@PlsqlTransient
		public boolean isActive() {
			return Boolean.TRUE.equals(active);
		}

		public Boolean getActive() {
			return active;
		}

		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	/** {@code getActive()} left out: the {@code boolean} of {@code isActive()} maps. */
	public static class MarkedGet {
		private boolean active;

		public boolean isActive() {
			return active;
		}

		@PlsqlTransient
		public Boolean getActive() {
			return active;
		}

		public void setActive(boolean active) {
			this.active = active;
		}
	}

	/** Both readers a {@code boolean}. */
	public static class PrimitiveTwins {
		private boolean active;

		public boolean isActive() {
			return active;
		}

		@PlsqlTransient
		public boolean getActive() {
			return active;
		}

		public void setActive(boolean active) {
			this.active = active;
		}
	}

	/** Both readers a {@code Boolean}. */
	public static class BoxedTwins {
		private Boolean active;

		@PlsqlTransient
		public Boolean isActive() {
			return active;
		}

		public Boolean getActive() {
			return active;
		}

		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	/** The field names the attribute and its literals, which the reader that maps takes. */
	public static class FieldAnnotations {
		@PlsqlAttr("ACTIVE")
		@PlsqlBoolean(trueValue = "S", falseValue = "N")
		private Boolean enabled;

		@PlsqlTransient
		public boolean isEnabled() {
			return Boolean.TRUE.equals(enabled);
		}

		public Boolean getEnabled() {
			return enabled;
		}

		public void setEnabled(Boolean enabled) {
			this.enabled = enabled;
		}
	}

	/** The reader left out is the superclass's. */
	public static class BaseMarkedIs {
		protected Boolean active;

		@PlsqlTransient
		public boolean isActive() {
			return Boolean.TRUE.equals(active);
		}
	}

	public static class InheritsMarkedIs extends BaseMarkedIs {
		public Boolean getActive() {
			return active;
		}

		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	/** The reader that maps is the superclass's, the one left out the subclass's. */
	public static class BaseReader {
		protected Boolean active;

		public Boolean getActive() {
			return active;
		}

		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	public static class InheritsReader extends BaseReader {
		@PlsqlTransient
		public boolean isActive() {
			return Boolean.TRUE.equals(active);
		}
	}

	/** The reader that maps is a {@code Boolean}, and the only setter takes a {@code boolean}. */
	public static class NoMatchingSetter {
		private boolean active;

		@PlsqlTransient
		public boolean isActive() {
			return active;
		}

		public Boolean getActive() {
			return active;
		}

		public void setActive(boolean active) {
			this.active = active;
		}
	}

	/** One reader, a {@code Boolean}, and its only setter a {@code boolean}: not a twin, the same message. */
	public static class OtherSetterOnly {
		private boolean active;

		public Boolean getActive() {
			return active;
		}

		public void setActive(boolean active) {
			this.active = active;
		}
	}

	/** A name, which maps, and a property of the application's own with two readers, both left out. */
	public static class BothMarked {
		private String name;
		private Boolean active;

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		@PlsqlTransient
		public boolean isActive() {
			return Boolean.TRUE.equals(active);
		}

		@PlsqlTransient
		public Boolean getActive() {
			return active;
		}

		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	/** The mark on the field: the whole property is the application's own. */
	public static class FieldMarked {
		private String name;
		@PlsqlTransient
		private Boolean active;

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		public boolean isActive() {
			return Boolean.TRUE.equals(active);
		}

		public Boolean getActive() {
			return active;
		}

		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	/** The mark on the setter: the whole property is the application's own. */
	public static class SetterMarked {
		private String name;
		private Boolean active;

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		public boolean isActive() {
			return Boolean.TRUE.equals(active);
		}

		public Boolean getActive() {
			return active;
		}

		@PlsqlTransient
		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	/** Neither reader marked: the two may answer differently. */
	public static class Unmarked {
		private Boolean active;

		public boolean isActive() {
			return Boolean.TRUE.equals(active);
		}

		public Boolean getActive() {
			return active;
		}

		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	/** The reader left out names an attribute: a contradiction. */
	public static class MarkedAndNamed {
		private Boolean active;

		@PlsqlTransient
		@PlsqlAttr("ACTIVE")
		public boolean isActive() {
			return Boolean.TRUE.equals(active);
		}

		public Boolean getActive() {
			return active;
		}

		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	/** The reader left out carries the literals, which it would never use. */
	public static class MarkedWithLiterals {
		private Boolean active;

		@PlsqlTransient
		@PlsqlBoolean(trueValue = "S", falseValue = "N")
		public boolean isActive() {
			return Boolean.TRUE.equals(active);
		}

		public Boolean getActive() {
			return active;
		}

		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	/** The mark on the field and on a reader: the same annotation in two places. */
	public static class FieldAndReaderMarked {
		@PlsqlTransient
		private Boolean active;

		@PlsqlTransient
		public boolean isActive() {
			return Boolean.TRUE.equals(active);
		}

		public Boolean getActive() {
			return active;
		}

		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	/** Both readers left out, and the field names an attribute for the property: a contradiction. */
	public static class BothMarkedAndNamed {
		@PlsqlAttr("ACTIVE")
		private Boolean active;

		@PlsqlTransient
		public boolean isActive() {
			return Boolean.TRUE.equals(active);
		}

		@PlsqlTransient
		public Boolean getActive() {
			return active;
		}

		public void setActive(Boolean active) {
			this.active = active;
		}
	}

	@PlsqlPackage("TWR_PKG")
	interface Twins {
		@PlsqlRoutine("ACTIVE_OF") String activeOf(MarkedIs value);
		@PlsqlRoutine("ACTIVE_OF") String activeOf(MarkedGet value);
		@PlsqlRoutine("ACTIVE_OF") String activeOf(PrimitiveTwins value);
		@PlsqlRoutine("ACTIVE_OF") String activeOf(BoxedTwins value);
		@PlsqlRoutine("ACTIVE_OF") String activeOf(FieldAnnotations value);
		@PlsqlRoutine("ACTIVE_OF") String activeOf(InheritsMarkedIs value);
		@PlsqlRoutine("ACTIVE_OF") String activeOf(InheritsReader value);
		@PlsqlRoutine("ACTIVE_OF") String activeOf(NoMatchingSetter value);

		@PlsqlRoutine("ACTIVE_WITH") MarkedIs markedIsWith(String active);
		@PlsqlRoutine("ACTIVE_WITH") MarkedGet markedGetWith(String active);
		@PlsqlRoutine("ACTIVE_WITH") PrimitiveTwins primitiveTwinsWith(String active);
		@PlsqlRoutine("ACTIVE_WITH") BoxedTwins boxedTwinsWith(String active);
		@PlsqlRoutine("ACTIVE_WITH") FieldAnnotations fieldAnnotationsWith(String active);
		@PlsqlRoutine("ACTIVE_WITH") InheritsMarkedIs inheritsMarkedIsWith(String active);
		@PlsqlRoutine("ACTIVE_WITH") InheritsReader inheritsReaderWith(String active);

		@PlsqlRoutine("REC_ACTIVE") String recordActiveOf(MarkedIs value);
		@PlsqlRoutine("REC_WITH") MarkedIs recordWith(String active);
		@PlsqlRoutine("ROWS_WITH") List<MarkedIs> rowsWith(String active);

		@PlsqlRoutine("NAME_OF") String nameOf(BothMarked value);
		@PlsqlRoutine("NAME_OF") String nameOf(FieldMarked value);
		@PlsqlRoutine("NAME_OF") String nameOf(SetterMarked value);
		@PlsqlRoutine("NAMED") BothMarked bothMarkedNamed(String name);
		@PlsqlRoutine("NAMED") FieldMarked fieldMarkedNamed(String name);
		@PlsqlRoutine("NAMED") SetterMarked setterMarkedNamed(String name);
	}

	@PlsqlPackage("TWR_PKG")
	interface Refused {
		@PlsqlRoutine("ACTIVE_OF") String activeOf(Unmarked value);
		@PlsqlRoutine("ACTIVE_OF") String activeOf(MarkedAndNamed value);
		@PlsqlRoutine("ACTIVE_OF") String activeOf(MarkedWithLiterals value);
		@PlsqlRoutine("ACTIVE_OF") String activeOf(FieldAndReaderMarked value);
		@PlsqlRoutine("ACTIVE_OF") String activeOf(BothMarkedAndNamed value);
		@PlsqlRoutine("ACTIVE_WITH") NoMatchingSetter noMatchingSetterWith(String active);
		@PlsqlRoutine("ACTIVE_WITH") OtherSetterOnly otherSetterOnlyWith(String active);
		@PlsqlRoutine("ROWS_WITH") List<Unmarked> unmarkedRowsWith(String active);
	}

	@PlsqlPackage("TWR_PKG")
	interface OneRefused {
		@PlsqlRoutine("ACTIVE_OF") String activeOf(Unmarked value);
	}

	private final Twins twins = pkg(Twins.class);
	private final Refused refused = pkg(Refused.class);

	@BeforeAll
	static void create() {
		execute("CREATE OR REPLACE TYPE twr_active_t AS OBJECT (active VARCHAR2(1))",
				"CREATE OR REPLACE TYPE twr_named_t AS OBJECT (name VARCHAR2(30))",
				"CREATE OR REPLACE PACKAGE twr_pkg AS TYPE active_rec IS RECORD (active VARCHAR2(1));"
						+ " FUNCTION active_of(p_value twr_active_t) RETURN VARCHAR2;"
						+ " FUNCTION active_with(p_active VARCHAR2) RETURN twr_active_t;"
						+ " FUNCTION rec_active(p_value active_rec) RETURN VARCHAR2;"
						+ " FUNCTION rec_with(p_active VARCHAR2) RETURN active_rec;"
						+ " FUNCTION rows_with(p_active VARCHAR2) RETURN SYS_REFCURSOR;"
						+ " FUNCTION name_of(p_value twr_named_t) RETURN VARCHAR2;"
						+ " FUNCTION named(p_name VARCHAR2) RETURN twr_named_t; END;",
				"CREATE OR REPLACE PACKAGE BODY twr_pkg AS"
						+ " FUNCTION active_of(p_value twr_active_t) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN NVL(p_value.active, 'NULL'); END;"
						+ " FUNCTION active_with(p_active VARCHAR2) RETURN twr_active_t IS BEGIN"
						+ " RETURN twr_active_t(p_active); END;"
						+ " FUNCTION rec_active(p_value active_rec) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN NVL(p_value.active, 'NULL'); END;"
						+ " FUNCTION rec_with(p_active VARCHAR2) RETURN active_rec IS r active_rec; BEGIN"
						+ " r.active := p_active; RETURN r; END;"
						+ " FUNCTION rows_with(p_active VARCHAR2) RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN"
						+ " OPEN c FOR SELECT p_active active FROM dual; RETURN c; END;"
						+ " FUNCTION name_of(p_value twr_named_t) RETURN VARCHAR2 IS BEGIN RETURN p_value.name; END;"
						+ " FUNCTION named(p_name VARCHAR2) RETURN twr_named_t IS BEGIN RETURN twr_named_t(p_name);"
						+ " END; END;");
	}

	@AfterAll
	static void drop() {
		execute("DROP PACKAGE twr_pkg", "DROP TYPE twr_active_t", "DROP TYPE twr_named_t");
	}

	private static void execute(String... statements) {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static MarkedIs markedIs(Boolean active) {
		MarkedIs value = new MarkedIs();
		value.setActive(active);
		return value;
	}

	@Test
	@DisplayName("isX() marked: getX()'s Boolean maps, null included, written to an OBJECT and read back from one")
	void marked_is() {
		assertThat(twins.activeOf(markedIs(true))).isEqualTo("Y");
		assertThat(twins.activeOf(markedIs(false))).isEqualTo("N");
		assertThat(twins.activeOf(markedIs(null))).isEqualTo("NULL");

		assertThat(twins.markedIsWith("Y").getActive()).isTrue();
		assertThat(twins.markedIsWith("N").getActive()).isFalse();
		assertThat(twins.markedIsWith(null).getActive()).isNull();
	}

	@Test
	@DisplayName("getX() marked: isX()'s boolean maps, both ways")
	void marked_get() {
		MarkedGet value = new MarkedGet();
		value.setActive(true);
		assertThat(twins.activeOf(value)).isEqualTo("Y");
		value.setActive(false);
		assertThat(twins.activeOf(value)).isEqualTo("N");

		assertThat(twins.markedGetWith("Y").isActive()).isTrue();
		assertThat(twins.markedGetWith("N").isActive()).isFalse();
	}

	@Test
	@DisplayName("both readers a boolean, and both a Boolean: the unmarked one maps, both ways")
	void the_same_type_twice() {
		PrimitiveTwins primitive = new PrimitiveTwins();
		primitive.setActive(true);
		assertThat(twins.activeOf(primitive)).isEqualTo("Y");
		assertThat(twins.primitiveTwinsWith("N").isActive()).isFalse();

		BoxedTwins boxed = new BoxedTwins();
		boxed.setActive(null);
		assertThat(twins.activeOf(boxed)).isEqualTo("NULL");
		boxed.setActive(true);
		assertThat(twins.activeOf(boxed)).isEqualTo("Y");
		assertThat(twins.boxedTwinsWith("N").getActive()).isFalse();
		assertThat(twins.boxedTwinsWith(null).getActive()).isNull();
	}

	@Test
	@DisplayName("the field's @PlsqlAttr and @PlsqlBoolean go to the reader that maps")
	void the_field_annotations() {
		FieldAnnotations value = new FieldAnnotations();
		value.setEnabled(true);
		assertThat(twins.activeOf(value)).isEqualTo("S");
		value.setEnabled(false);
		assertThat(twins.activeOf(value)).isEqualTo("N");

		assertThat(twins.fieldAnnotationsWith("S").getEnabled()).isTrue();
		assertThat(twins.fieldAnnotationsWith("N").getEnabled()).isFalse();
	}

	@Test
	@DisplayName("one reader in a superclass, either the one marked or the one that maps")
	void inherited_readers() {
		InheritsMarkedIs markedInBase = new InheritsMarkedIs();
		markedInBase.setActive(true);
		assertThat(twins.activeOf(markedInBase)).isEqualTo("Y");
		assertThat(twins.inheritsMarkedIsWith(null).getActive()).isNull();

		InheritsReader readerInBase = new InheritsReader();
		readerInBase.setActive(false);
		assertThat(twins.activeOf(readerInBase)).isEqualTo("N");
		assertThat(twins.inheritsReaderWith("Y").getActive()).isTrue();
	}

	@Test
	@DisplayName("a RECORD's field and a cursor's column, through the reader that maps")
	void a_record_and_a_cursor() {
		assertThat(twins.recordActiveOf(markedIs(true))).isEqualTo("Y");
		assertThat(twins.recordActiveOf(markedIs(null))).isEqualTo("NULL");
		assertThat(twins.recordWith("N").getActive()).isFalse();
		assertThat(twins.recordWith(null).getActive()).isNull();
		assertThat(twins.rowsWith("Y")).singleElement().extracting(MarkedIs::getActive).isEqualTo(true);
		assertThat(twins.rowsWith(null)).singleElement().extracting(MarkedIs::getActive).isNull();
	}

	@Test
	@DisplayName("both readers marked, or the mark on the field or on the setter: the property is the application's own")
	void the_whole_property() {
		BothMarked both = new BothMarked();
		both.setName("Ana");
		both.setActive(true);
		assertThat(twins.nameOf(both)).isEqualTo("Ana");
		BothMarked bothRead = twins.bothMarkedNamed("Bia");
		assertThat(bothRead.getName()).isEqualTo("Bia");
		assertThat(bothRead.getActive()).isNull();

		FieldMarked field = new FieldMarked();
		field.setName("Caio");
		assertThat(twins.nameOf(field)).isEqualTo("Caio");
		assertThat(twins.fieldMarkedNamed("Duda").getActive()).isNull();

		SetterMarked setter = new SetterMarked();
		setter.setName("Enzo");
		assertThat(twins.nameOf(setter)).isEqualTo("Enzo");
		assertThat(twins.setterMarkedNamed("Fabi").getActive()).isNull();
	}

	@Test
	@DisplayName("validate passes an interface whose JavaBeans have one reader marked, on every path")
	void validate_passes() {
		assertThatCode(() -> PlsqlPackages.validate(twins)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("neither reader marked: refused, naming both and the way out, on a call, a cursor and validate")
	void neither_marked() {
		String message = "Unmarked: getActive() and isActive() both read the property active, and may answer"
				+ " differently; mark the one that does not map @PlsqlTransient, keep one of them, or map the type"
				+ " with a record or another class";
		assertThatThrownBy(() -> refused.activeOf(new Unmarked())).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith(message);
		assertThatThrownBy(() -> refused.unmarkedRowsWith("Y")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith(message);
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(OneRefused.class)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageEndingWith(message);
	}

	@Test
	@DisplayName("the reader left out names an attribute or carries literals: a contradiction, refused")
	void the_reader_left_out_annotated() {
		assertThatThrownBy(() -> refused.activeOf(new MarkedAndNamed())).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("MarkedAndNamed.isActive() is @PlsqlTransient, which leaves it out, and"
						+ " @PlsqlAttr, which only a reader that maps uses: keep one");
		assertThatThrownBy(() -> refused.activeOf(new MarkedWithLiterals()))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("MarkedWithLiterals.isActive() is @PlsqlTransient, which leaves it out, and"
						+ " @PlsqlBoolean, which only a reader that maps uses: keep one");
	}

	@Test
	@DisplayName("the mark on the field and on a reader: in two places, refused")
	void the_mark_in_two_places() {
		assertThatThrownBy(() -> refused.activeOf(new FieldAndReaderMarked()))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("FieldAndReaderMarked.active declares @PlsqlTransient in more than one place:"
						+ " the field active and isActive(); on a reader, it leaves that reader out, and on the field"
						+ " or the setter, the whole property: keep one");
	}

	@Test
	@DisplayName("both readers marked, and the field names an attribute: a contradiction, refused")
	void both_marked_and_named() {
		assertThatThrownBy(() -> refused.activeOf(new BothMarkedAndNamed())).isInstanceOf(PlsqlMappingException.class)
				.hasMessageEndingWith("BothMarkedAndNamed.active is @PlsqlTransient, which says it has no attribute"
						+ " in the database, and @PlsqlAttr, which names one: keep one");
	}

	@Test
	@DisplayName("the reader that maps is a Boolean, and the only setter takes a boolean: written, and refused on read")
	void no_matching_setter() {
		NoMatchingSetter value = new NoMatchingSetter();
		value.setActive(true);
		assertThat(twins.activeOf(value)).isEqualTo("Y");

		assertThatThrownBy(() -> refused.noMatchingSetterWith("Y")).isInstanceOf(PlsqlMappingException.class)
				.hasMessage("noMatchingSetterWith(String): NoMatchingSetter.active has no setter that takes what its"
						+ " getter returns, Boolean, and the value read from the database would be discarded:"
						+ " setActive(boolean) takes another type");
		assertThatThrownBy(() -> refused.otherSetterOnlyWith("Y")).isInstanceOf(PlsqlMappingException.class)
				.hasMessage("otherSetterOnlyWith(String): OtherSetterOnly.active has no setter that takes what its"
						+ " getter returns, Boolean, and the value read from the database would be discarded:"
						+ " setActive(boolean) takes another type");
	}
}
