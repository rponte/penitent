package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.internal.convert.CompositeType;
import io.github.rponte.penitent.internal.metadata.Dictionary;
import io.github.rponte.penitent.internal.metadata.Dictionary.Attribute;
import io.github.rponte.penitent.internal.metadata.Dictionary.CollectionOf;
import io.github.rponte.penitent.internal.metadata.Dictionary.Element;

/**
 * Every package type of the fixtures that a routine takes, described both ways where both exist, before 18c, as on
 * 12.2: from {@code ALL_PLSQL_TYPES}, {@code ALL_PLSQL_TYPE_ATTRS} and {@code ALL_PLSQL_COLL_TYPES}, as from 12.1 on,
 * and from the routines' {@code ALL_ARGUMENTS} rows below an argument, as on 11.2, which has none of those views
 * (#451). The descriptions are the same, but for what the arguments do not give, each compared as such: an
 * {@code INDEX BY}'s key, which they list as {@code PL/SQL TABLE}, and a cursor's {@code %ROWTYPE}, which they do not
 * name, nor its package's cursors. From 18c on, {@code ALL_ARGUMENTS} lists a composite in one row, so there is one
 * way only.
 */
class PackageTypesFromArgumentsTest extends OracleIntegrationTest {

	/** The package types the fixtures' routines take, by package, as their arguments name them. */
	private static Map<String, List<String>> typesTaken(Connection connection) throws SQLException {
		Map<String, List<String>> types = new TreeMap<>();
		try (PreparedStatement s = connection.prepareStatement("""
				select distinct type_name, type_subname
				  from user_arguments
				 where type_owner = user and type_subname is not null
				 order by type_name, type_subname""");
				ResultSet r = s.executeQuery()) {
			while (r.next()) {
				types.computeIfAbsent(r.getString(1), k -> new ArrayList<>()).add(r.getString(2));
			}
		}
		return types;
	}

	@Test
	@DisplayName("before 18c, every package type a routine takes is described the same from ALL_ARGUMENTS as from the"
			+ " views of a package's types, but for an INDEX BY's key and a cursor's %ROWTYPE")
	void the_same_both_ways() throws SQLException {
		assumeTrue(DATABASE_MAJOR_VERSION < 18, "from 18c on, ALL_ARGUMENTS lists a composite argument in one row,"
				+ " without its fields");
		List<String> differences = new ArrayList<>();
		List<String> gaps = new ArrayList<>();
		int records = 0;
		int collections = 0;
		try (Connection connection = DATA_SOURCE.getConnection()) {
			String owner = connection.getMetaData().getUserName();
			Dictionary dictionary = new Dictionary(connection);
			for (Map.Entry<String, List<String>> pkg : typesTaken(connection).entrySet()) {
				String packageName = pkg.getKey();
				List<String> names = pkg.getValue();
				Map<String, String> typecodes = dictionary.typecodesOf(owner, packageName, names);
				Map<String, String> fromArguments = dictionary.typecodesFromArguments(owner, packageName, names);
				if (!typecodes.equals(fromArguments)) {
					differences.add(packageName + " typecodes: " + typecodes + " / " + fromArguments);
				}
				List<String> recordNames = names.stream().filter(n -> "PL/SQL RECORD".equals(typecodes.get(n))).toList();
				Map<String, List<Attribute>> fields = dictionary.attributesOf(CompositeType.Kind.PLSQL_RECORD, owner,
						packageName, recordNames);
				Map<String, List<Attribute>> fieldsFromArguments = dictionary.recordFieldsFromArguments(owner,
						packageName, recordNames);
				for (String record : recordNames) {
					records++;
					compareFields(packageName + "." + record, fields.get(record), fieldsFromArguments.get(record),
							differences, gaps);
				}
				List<String> collectionNames = names.stream().filter(n -> "COLLECTION".equals(typecodes.get(n)))
						.toList();
				Map<String, CollectionOf> elements = dictionary.collectionsOf(owner, packageName, collectionNames);
				Map<String, CollectionOf> elementsFromArguments = dictionary.collectionsFromArguments(owner,
						packageName, collectionNames);
				for (String collection : collectionNames) {
					collections++;
					compareCollections(packageName + "." + collection, elements.get(collection),
							elementsFromArguments.get(collection), differences, gaps);
				}
			}
		}
		System.out.println(records + " RECORDs and " + collections + " collections compared; what the arguments do not"
				+ " give: " + gaps);
		assertThat(records).as("RECORDs compared").isGreaterThan(40);
		assertThat(collections).as("collections compared").isGreaterThan(40);
		assertThat(differences).as("differences").isEmpty();
	}

	@Test
	@DisplayName("before 18c, a package type of another schema that the routines take only through a synonym of its"
			+ " package, public or private, is described the same from ALL_ARGUMENTS")
	void through_a_synonym_only() throws SQLException {
		assumeTrue(DATABASE_MAJOR_VERSION < 18, "from 18c on, ALL_ARGUMENTS lists a composite argument in one row,"
				+ " without its fields");
		List<String> differences = new ArrayList<>();
		List<String> gaps = new ArrayList<>();
		try (Connection connection = DATA_SOURCE.getConnection()) {
			Dictionary dictionary = new Dictionary(connection);
			String owner = "PENITENT_IT_CORE_OWNER";
			String packageName = "SYN_TYPES_PKG";
			assertThat(dictionary.typecodesFromArguments(owner, packageName, List.of("ENTRY_T", "ENTRY_LIST_T")))
					.isEqualTo(dictionary.typecodesOf(owner, packageName, List.of("ENTRY_T", "ENTRY_LIST_T")));
			compareFields(packageName + ".ENTRY_T",
					dictionary.attributesOf(CompositeType.Kind.PLSQL_RECORD, owner, packageName, List.of("ENTRY_T"))
							.get("ENTRY_T"),
					dictionary.recordFieldsFromArguments(owner, packageName, List.of("ENTRY_T")).get("ENTRY_T"),
					differences, gaps);
			compareCollections(packageName + ".ENTRY_LIST_T",
					dictionary.collectionsOf(owner, packageName, List.of("ENTRY_LIST_T")).get("ENTRY_LIST_T"),
					dictionary.collectionsFromArguments(owner, packageName, List.of("ENTRY_LIST_T")).get("ENTRY_LIST_T"),
					differences, gaps);
		}
		assertThat(differences).as("differences").isEmpty();
		assertThat(gaps).isEmpty();
	}

	/**
	 * Whether a {@code %ROWTYPE} the views name is one the arguments do not name: a cursor's, which they leave without a
	 * name, or a table's they name as another table of its shape, which binds the same (#351, #393).
	 */
	private static boolean rowtypeGap(String viewName, String viewPackage, String viewOwner, String argumentsName,
			String argumentsOwner) {
		if (viewName == null || !viewName.endsWith("%ROWTYPE")) {
			return false;
		}
		return argumentsName == null || viewPackage != null
				|| argumentsName.endsWith("%ROWTYPE") && !(viewName.equals(argumentsName)
						&& Objects.equals(viewOwner, argumentsOwner));
	}

	/** {@code CHAR_USED}, a text's: 12.2's views give {@code B} for any other type too, which nothing reads. */
	private static String charUsedCompared(String typeName, String viewCharUsed, String argumentsCharUsed) {
		boolean text = typeName != null && (typeName.contains("CHAR") || typeName.equals("VARCHAR"));
		return text ? argumentsCharUsed : viewCharUsed;
	}

	private static void compareFields(String type, List<Attribute> views, List<Attribute> arguments,
			List<String> differences, List<String> gaps) {
		if (views == null || arguments == null || views.size() != arguments.size()) {
			differences.add(type + ": " + views + " / " + arguments);
			return;
		}
		for (int i = 0; i < views.size(); i++) {
			Attribute v = views.get(i);
			Attribute a = arguments.get(i);
			if (rowtypeGap(v.typeName(), v.typePackage(), v.typeOwner(), a.typeName(), a.typeOwner())) {
				gaps.add(type + "." + v.name() + " " + v.typeOwner() + "." + v.typePackage() + "." + v.typeName()
						+ " as " + a.typeOwner() + "." + a.typeName());
				continue;
			}
			String charUsed = charUsedCompared(v.typeName(), v.charUsed(), a.charUsed());
			Attribute compared = new Attribute(a.position(), a.name(), a.typeName(), a.typeOwner(), a.typePackage(),
					a.modifier(), a.precision(), a.scale(), a.length(), charUsed);
			if (!compared.equals(v)) {
				differences.add(type + "." + v.name() + ": " + v + " / " + a);
			}
		}
	}

	private static void compareCollections(String type, CollectionOf views, CollectionOf arguments,
			List<String> differences, List<String> gaps) {
		if (views == null || arguments == null) {
			differences.add(type + ": " + views + " / " + arguments);
			return;
		}
		if (views.indexBy() == null ? arguments.indexBy() != null
				: !Dictionary.UNKNOWN_KEY.equals(arguments.indexBy())) {
			differences.add(type + " index by: " + views.indexBy() + " / " + arguments.indexBy());
		} else if (views.indexBy() != null) {
			gaps.add(type + " INDEX BY " + views.indexBy());
		}
		Element v = views.element();
		Element a = arguments.element();
		if (rowtypeGap(v.name(), v.packageName(), v.owner(), a.name(), a.owner())) {
			gaps.add(type + " of " + v.owner() + "." + v.packageName() + "." + v.name() + " as " + a.owner() + "."
					+ a.name());
			return;
		}
		String charUsed = charUsedCompared(v.name(), v.charUsed(), a.charUsed());
		Element compared = new Element(a.owner(), a.packageName(), a.name(), a.modifier(), a.precision(), a.scale(),
				a.length(), charUsed);
		if (!Objects.equals(compared, v)) {
			differences.add(type + " element: " + v + " / " + a);
		}
	}
}
