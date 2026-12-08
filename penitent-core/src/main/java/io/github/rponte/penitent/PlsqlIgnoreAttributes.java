package io.github.rponte.penitent;

import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * Attributes of an OBJECT, a RECORD or a {@code %ROWTYPE} that this class does not map, named as Oracle names them:
 * an OBJECT's attributes, a RECORD's fields, a {@code %ROWTYPE}'s columns.
 *
 * <p>Every attribute of the type must have a property in the class, or Penitent refuses the class: an attribute
 * forgotten would have its value lost. A wide legacy type often has attributes the application does not use, or of a
 * type Penitent does not map, as an {@code XMLTYPE} or a {@code REF}; this annotation names them, instead of
 * properties declared only to pass {@code null}.
 *
 * <pre>{@code
 * @PlsqlIgnoreAttributes({ "XML_DOC", "GEOMETRY" })
 * record Customer(Long id, String name) { }
 * }</pre>
 *
 * <ul>
 * <li><b>Reading</b>, an {@code OUT}, a return value or an element read, the attributes are skipped: neither read,
 * nor their types checked. Except an {@code XMLTYPE}, which Oracle's driver reads all the same, as every attribute of
 * the value, and cannot read without Oracle's XML jars: without them, such a class is refused for reading, by
 * {@link PlsqlPackages#validate} and before the first call, where the driver failed with {@code ORA-17001}.</li>
 * <li><b>Writing</b>, an {@code IN}, an {@code IN OUT} or an element sent, the class is refused, since Penitent would
 * have to send {@code NULL} in those attributes, and a routine that writes from the value, as
 * {@code UPDATE ... SET ROW = p_customer}, would empty them, without a word. Declare {@link #writesNull()} when the
 * routine expects {@code NULL} there.</li>
 * <li><b>A name the type does not have</b> is tolerated, and logged once as a warning: as a release that is ready for
 * an attribute before the schema adds it, without downtime, declares it; or a name left behind after the attribute
 * was dropped. A misspelled name leaves the real attribute uncovered, which is refused as any other.</li>
 * </ul>
 *
 * <p>An attribute both ignored and mapped by a property is refused: one of the two is a mistake.
 *
 * <p>In a test with {@code penitent-test}, a stub or a {@code verify} that matches a value of this class by
 * {@code eq} compares every attribute but the ignored ones, at any depth.
 *
 * @see PlsqlTransient for the other side, a Java property the database does not have
 */
@Retention(RUNTIME)
@Target(TYPE)
public @interface PlsqlIgnoreAttributes {

	/** The Oracle names of the attributes this class does not map. */
	String[] value();

	/**
	 * Whether a value of this class may be written, sending {@code NULL} in the attributes it ignores: only when the
	 * routines that receive it expect {@code NULL} there. Off, writing is refused, saying so.
	 */
	boolean writesNull() default false;
}
