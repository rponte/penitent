package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A type as the dictionary describes it, one sealed family (#611): a leaf, a composite or a collection, which whoever
 * uses it tells apart by its class, not by which of its fields is {@code null}.
 */
class OracleTypeDescriptionTest {

	@Test
	@DisplayName("a scalar, a composite and a collection, and nothing else")
	void the_family() {
		assertThat(OracleTypeDescription.class.isSealed()).isTrue();
		assertThat(OracleTypeDescription.class.getPermittedSubclasses()).containsExactlyInAnyOrder(OracleScalar.class,
				CompositeType.class, CollectionType.class);
	}

	@Test
	@DisplayName("a collection holds one element, a description, as the dictionary lists it, its INDEX BY, and its"
			+ " type resolved once")
	void a_collection_holds_one_element() {
		assertThat(Arrays.stream(CollectionType.class.getRecordComponents()).map(RecordComponent::getName))
				.containsExactly("bindName", "element", "elementTypeName", "indexBy",
						"scalarType", "inPackage");
		assertThat(CollectionType.class.getRecordComponents()[1].getType()).isEqualTo(OracleTypeDescription.class);
	}

	@Test
	@DisplayName("a collection of scalars resolves its element's type with it; of composites or collections, none")
	void the_elements_type() {
		CollectionType numbers = new CollectionType("APP.NUMBERS_T", OracleScalar.of("NUMBER"));
		CompositeType point = new CompositeType(CompositeType.Kind.OBJECT, "APP", null, "POINT_T", "POINT_T");
		CollectionType points = new CollectionType("APP.POINTS_T", point, "POINT_T", null);
		CollectionType matrix = new CollectionType("APP.MATRIX_T", numbers, "NUMBERS_T", null);

		assertThat(numbers.scalarType()).isInstanceOf(OracleNumber.class);
		assertThat(points.scalarType()).isNull();
		assertThat(matrix.scalarType()).isNull();
		assertThat(matrix.innermost()).isSameAs(numbers);
	}

	@Test
	@DisplayName("what a collection holds, told by its element's class")
	void told_by_its_class() {
		CompositeType point = new CompositeType(CompositeType.Kind.OBJECT, "APP", null, "POINT_T", "POINT_T");
		assertThat(kind(new CollectionType("APP.NAMES_T", OracleScalar.of("VARCHAR2")))).isEqualTo("scalar VARCHAR2");
		assertThat(kind(new CollectionType("APP.POINTS_T", point, "POINT_T", null))).isEqualTo("composite POINT_T");
		assertThat(kind(new CollectionType("APP.MATRIX_T", new CollectionType("APP.NAMES_T",
				OracleScalar.of("VARCHAR2")), "NAMES_T", null))).isEqualTo("collection APP.NAMES_T");
	}

	private static String kind(CollectionType collection) {
		// Java 17, the library's floor, has no pattern in a switch: the sealed family is told apart by instanceof
		OracleTypeDescription element = collection.element();
		if (element instanceof OracleScalar scalar) {
			return "scalar " + scalar.type();
		}
		if (element instanceof CompositeType composite) {
			return "composite " + composite.simpleName();
		}
		return "collection " + ((CollectionType) element).bindName();
	}
}
