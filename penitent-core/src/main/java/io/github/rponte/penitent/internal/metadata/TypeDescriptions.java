package io.github.rponte.penitent.internal.metadata;

import java.sql.Connection;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import io.github.rponte.penitent.internal.convert.CompositeType;
import io.github.rponte.penitent.internal.metadata.TypeDescription.TypeName;

/**
 * The types a proxy has described (#169), each read once, whole, and kept while the proxy lives, beside the bindings
 * its {@code TypeCache} keeps. The validation of a method, the collections of its parameters and the bindings of their
 * values ask for the same types: they read them here, instead of each asking the dictionary again. Cleared with the
 * rest of the proxy's types, when one changed in the database.
 *
 * <p><b>Read by level.</b> A type asked for is read, and then the types it refers to are read ahead, a level at a time:
 * the typecodes of the types its attributes and its element name, in a query per owner and package, then those
 * collections in a query, then those composites' attributes in a query, and so on. So a type nested several levels
 * deep costs a query per view and level, not per type. Never a recursive query over the views, which #173 measured
 * far slower.
 *
 * <p><b>Reading ahead raises nothing.</b> A type read ahead that is not there is kept as not there, as reading it on
 * demand would; and a failure reading ahead stops it, quietly, leaving the rest to be read on demand. Only what is
 * asked for raises, when it is asked for, so that the error names the type a binding asks for. Since a method's first
 * call binds what it maps all the way down (#178), that is still that first call, whatever the values.
 */
public final class TypeDescriptions {

	/** How many levels are read ahead: well beyond any type, and a bound if a type ever referred to itself. */
	private static final int MAX_LEVELS = 32;

	private final ConcurrentMap<CompositeType, TypeDescription.Composite> composites = new ConcurrentHashMap<>();
	private final ConcurrentMap<TypeName, TypeDescription.Collection> collections = new ConcurrentHashMap<>();
	private final ConcurrentMap<TypeName, Optional<String>> typecodes = new ConcurrentHashMap<>();
	private final ConcurrentMap<Dictionary.ObjectName, Optional<Dictionary.ObjectName>> synonyms =
			new ConcurrentHashMap<>();
	/** The {@code NOT NULL} fields of each package RECORD asked about (#436), asked of PL/SQL once. */
	private final ConcurrentMap<CompositeType, Set<String>> notNull = new ConcurrentHashMap<>();
	/** Whether the database describes each package RECORD with an integer field of PL/SQL to the driver (#478). */
	private final ConcurrentMap<CompositeType, Boolean> describable = new ConcurrentHashMap<>();
	/** Whether the driver describes each package collection of a schema's type, by its name (#653). */
	private final ConcurrentMap<String, Boolean> describableCollections = new ConcurrentHashMap<>();

	/** {@code CHECK_NOT_NULL_RECORD_FIELDS}: off, no field is a candidate, so none is asked about or refused (#483). */
	private final boolean checkNotNull;

	/** Descriptions that ask which fields of a RECORD are {@code NOT NULL} when {@code checkNotNull}. */
	public TypeDescriptions(boolean checkNotNull) {
		this.checkNotNull = checkNotNull;
	}

	/** {@code type}'s attributes, none if it is not there; read, with what it refers to, if it was not described yet. */
	public TypeDescription.Composite composite(CompositeType type, Dictionary dictionary) {
		TypeDescription.Composite known = composites.get(type);
		if (known != null) {
			return known;
		}
		read(dictionary, Set.of(type), Set.of());
		return composites.get(type);
	}

	/** The collection {@code name}, of a package or of the schema; read, with what it holds, if it was not yet. */
	public TypeDescription.Collection collection(TypeName name, Dictionary dictionary) {
		TypeDescription.Collection known = collections.get(name);
		if (known != null) {
			return known;
		}
		read(dictionary, Set.of(), Set.of(name));
		return collections.get(name);
	}

	/** The typecode of {@code name}, as {@code OBJECT} or {@code COLLECTION}, or empty if it is not there. */
	public Optional<String> typecode(TypeName name, Dictionary dictionary) {
		Optional<String> known = typecodes.get(name);
		if (known != null) {
			return known;
		}
		readTypecodes(dictionary, Set.of(name));
		return typecodes.get(name);
	}

	/** Forgets every type it described: the next request reads them again. */
	public void clear() {
		composites.clear();
		collections.clear();
		typecodes.clear();
		synonyms.clear();
		notNull.clear();
		describable.clear();
		describableCollections.clear();
	}

	/** How the dictionary names a RECORD's field of {@code PLS_INTEGER}, {@code BINARY_INTEGER} or a subtype of theirs. */
	private static final Set<String> PLSQL_INTEGERS = Set.of("PL/SQL PLS INTEGER", "PL/SQL BINARY INTEGER");

	/**
	 * The fields of a package RECORD of {@code PLS_INTEGER}, {@code BINARY_INTEGER} or a subtype of theirs, in Oracle's
	 * order (#478): one of them may be of a subtype with a {@code RANGE}, such as {@code NATURAL}, which the database
	 * cannot describe to the driver. The dictionary names every such subtype alike, so only the type tells, as a whole.
	 */
	public List<String> plsqlIntegerFields(CompositeType type, Dictionary dictionary) {
		if (type.kind() != CompositeType.Kind.PLSQL_RECORD) {
			return List.of();
		}
		return composite(type, dictionary).attributes().stream().filter(a -> PLSQL_INTEGERS.contains(a.typeName()))
				.map(Dictionary.Attribute::name).toList();
	}

	/**
	 * Whether the database describes {@code type} to the driver: asked with {@code ask} the first time, then kept while
	 * the proxy lives (#478). An answer of {@code null}, for a failure that says neither, is not kept.
	 */
	public boolean describable(CompositeType type, java.util.function.Function<CompositeType, Boolean> ask) {
		Boolean known = describable.get(type);
		if (known != null) {
			return known;
		}
		Boolean answer = ask.apply(type);
		if (answer == null) {
			return true;
		}
		describable.putIfAbsent(type, answer);
		return answer;
	}

	/**
	 * Whether the driver describes the package collection {@code collection}, by its name: asked with {@code ask} the
	 * first time, then kept while the proxy lives (#653). An answer of {@code null}, for a failure that says neither,
	 * is not kept.
	 */
	public boolean describable(String collection, java.util.function.Supplier<Boolean> ask) {
		Boolean known = describableCollections.get(collection);
		if (known != null) {
			return known;
		}
		Boolean answer = ask.get();
		if (answer == null) {
			return true;
		}
		describableCollections.putIfAbsent(collection, answer);
		return answer;
	}

	/**
	 * The fields of {@code type} that may be asked whether they are {@code NOT NULL} (see {@link NotNullFields}): every
	 * field of a package RECORD, but an {@code INDEX BY} one, which answers as one without a constraint; none of an
	 * OBJECT, whose attributes cannot be {@code NOT NULL}, nor of a {@code %ROWTYPE}, a cursor's included, whose fields
	 * do not inherit the columns' constraints. None at all with {@code CHECK_NOT_NULL_RECORD_FIELDS} off (#483), so that
	 * nothing is asked of the database, nor refused.
	 */
	public List<String> notNullCandidates(CompositeType type, Dictionary dictionary) {
		if (!checkNotNull || type.kind() != CompositeType.Kind.PLSQL_RECORD || type.isCursorRowtype()) {
			return List.of();
		}
		List<String> candidates = new java.util.ArrayList<>();
		for (Dictionary.Attribute attribute : composite(type, dictionary).attributes()) {
			TypeName reference = referenceOf(attribute, type.schema());
			boolean indexBy = reference != null && reference.packageName() != null
					&& typecode(reference, dictionary).filter("COLLECTION"::equals).isPresent()
					&& collection(reference, dictionary).indexBy() != null;
			if (!indexBy) {
				candidates.add(attribute.name());
			}
		}
		return List.copyOf(candidates);
	}

	/**
	 * Which of {@code candidates}, fields of {@code type}, are {@code NOT NULL} (#436): asked of PL/SQL the first time,
	 * on {@code connection}, then kept while the proxy lives. None to ask, none.
	 */
	public Set<String> notNullFields(CompositeType type, List<String> candidates, Connection connection) {
		if (candidates.isEmpty()) {
			return Set.of();
		}
		Set<String> known = notNull.get(type);
		if (known != null) {
			return known;
		}
		askNotNull(Map.of(type, candidates), connection);
		return notNull.get(type);
	}

	/**
	 * Asks which fields of each type of {@code pending}, a type with the fields to ask about, are {@code NOT NULL},
	 * those not asked yet, in one round trip (#479), and keeps the answers while the proxy lives.
	 */
	public void askNotNull(Map<CompositeType, List<String>> pending, Connection connection) {
		Map<CompositeType, List<String>> unknown = new LinkedHashMap<>();
		pending.forEach((type, candidates) -> {
			if (!candidates.isEmpty() && !notNull.containsKey(type)) {
				unknown.put(type, candidates);
			}
		});
		if (unknown.isEmpty()) {
			return;
		}
		NotNullFields.detect(unknown, connection).forEach(notNull::putIfAbsent);
	}

	/** The types asked for, as on demand, then what they refer to, ahead. */
	private void read(Dictionary dictionary, Set<CompositeType> askedComposites, Set<TypeName> askedCollections) {
		Level level = readLevel(dictionary, askedComposites, askedCollections);
		try {
			for (int i = 0; i < MAX_LEVELS && !level.isEmpty(); i++) {
				Wanted next = referredBy(dictionary, level);
				level = readLevel(dictionary, next.composites(), next.collections());
			}
		} catch (RuntimeException e) {
			// reading ahead only: what was not read is read on demand, and raises then, as it did
		}
	}

	/** What one level read: the composites and collections it described. */
	private record Level(Set<TypeDescription.Composite> composites, Set<TypeDescription.Collection> collections) {

		boolean isEmpty() {
			return composites.isEmpty() && collections.isEmpty();
		}
	}

	/** What the next level reads: the composites and collections a level refers to. */
	private record Wanted(Set<CompositeType> composites, Set<TypeName> collections) {
	}

	/** The composites and collections not described yet, each kind in a query per owner and package. */
	private Level readLevel(Dictionary dictionary, Set<CompositeType> wantedComposites, Set<TypeName> wantedCollections) {
		Set<TypeDescription.Composite> readComposites = new HashSet<>();
		Map<List<Object>, List<CompositeType>> compositeGroups = new LinkedHashMap<>();
		for (CompositeType type : wantedComposites) {
			if (!composites.containsKey(type)) {
				compositeGroups.computeIfAbsent(List.of(type.kind(), type.schema(), String.valueOf(type.container())),
						k -> new java.util.ArrayList<>()).add(type);
			}
		}
		for (List<CompositeType> group : compositeGroups.values()) {
			CompositeType first = group.get(0);
			Map<String, List<Dictionary.Attribute>> attributes = dictionary.attributesOf(first.kind(), first.schema(),
					first.container(), group.stream().map(CompositeType::simpleName).toList());
			Map<TypeName, TypeName> behind = behindSynonyms(dictionary, attributes.values().stream()
					.flatMap(List::stream).map(attribute -> referenceOf(attribute, first.schema()))
					.filter(java.util.Objects::nonNull).toList());
			for (CompositeType type : group) {
				TypeDescription.Composite described = new TypeDescription.Composite(type,
						attributes.getOrDefault(type.simpleName(), List.of()).stream()
								.map(attribute -> behind(attribute, first.schema(), behind)).toList());
				if (composites.putIfAbsent(type, described) == null) {
					readComposites.add(described);
				}
			}
		}

		Set<TypeDescription.Collection> readCollections = new HashSet<>();
		Map<List<String>, List<TypeName>> collectionGroups = new LinkedHashMap<>();
		Set<TypeName> pendingCollections = new HashSet<>(wantedCollections);
		for (TypeName name : pendingCollections) {
			if (!collections.containsKey(name)) {
				collectionGroups.computeIfAbsent(java.util.Arrays.asList(name.owner(), name.packageName()),
						k -> new java.util.ArrayList<>()).add(name);
			}
		}
		for (List<TypeName> group : collectionGroups.values()) {
			TypeName first = group.get(0);
			Map<String, Dictionary.CollectionOf> found = dictionary.collectionsOf(first.owner(), first.packageName(),
					group.stream().map(TypeName::name).toList());
			Map<TypeName, TypeName> behind = behindSynonyms(dictionary, found.values().stream()
					.map(collection -> referenceOf(collection.element(), first.owner()))
					.filter(java.util.Objects::nonNull).toList());
			for (TypeName name : group) {
				Dictionary.CollectionOf collection = found.get(name.name());
				Dictionary.Element element = collection == null ? null
						: behind(collection.element(), name.owner(), behind);
				TypeDescription.Collection described = new TypeDescription.Collection(name, element,
						element == null ? "" : element.name(), collection == null ? null : collection.indexBy());
				if (collections.putIfAbsent(name, described) == null) {
					readCollections.add(described);
				}
			}
		}
		return new Level(readComposites, readCollections);
	}

	/**
	 * The composites and collections the types of {@code level} refer to: the typecodes of the types named are read
	 * first, all of them at once, and decide which each is. The rules are those of reading on demand: an attribute's
	 * type, in {@code TypeBinding.shapeOf}; a collection's element, in {@code RoutineMetadata.collectionTypeOf}. A type
	 * whose typecode is not there is not read ahead: asked for, it raises what it raises.
	 */
	private Wanted referredBy(Dictionary dictionary, Level level) {
		Map<TypeName, String> attributeTypes = new LinkedHashMap<>();
		for (TypeDescription.Composite composite : level.composites()) {
			for (Dictionary.Attribute attribute : composite.attributes()) {
				if (attribute.isRef() || attribute.isXmlType()
						|| attribute.typeOwner() == null && attribute.typePackage() == null) {
					continue;
				}
				String owner = attribute.typeOwner() != null ? attribute.typeOwner() : composite.type().schema();
				attributeTypes.put(new TypeName(owner, attribute.typePackage(), attribute.typeName()), null);
			}
		}
		Map<TypeName, CompositeType> elementComposites = new LinkedHashMap<>();
		Set<TypeName> elementTypes = new HashSet<>();
		for (TypeDescription.Collection collection : level.collections()) {
			Dictionary.Element element = collection.element();
			if (element == null || element.isRef() || element.isXmlType()) {
				continue;
			}
			String schema = collection.name().owner();
			String owner = element.owner() != null ? element.owner() : schema;
			boolean mayBeCollection = element.packageName() != null || element.owner() != null && element.name() != null
					&& !element.name().endsWith("%ROWTYPE");
			TypeName named = new TypeName(owner, element.packageName(), element.name());
			if (mayBeCollection) {
				elementTypes.add(named);
			}
			CompositeType composite = RoutineMetadata.elementOf(schema, element.owner(), element.packageName(),
					element.name());
			if (composite != null) {
				elementComposites.put(named, composite);
			}
		}
		Set<TypeName> named = new HashSet<>(attributeTypes.keySet());
		named.addAll(elementTypes);
		readTypecodes(dictionary, named);

		Set<CompositeType> next = new HashSet<>();
		Set<TypeName> nextCollections = new HashSet<>();
		for (TypeName type : attributeTypes.keySet()) {
			Optional<String> typecode = typecodes.getOrDefault(type, Optional.empty());
			if (typecode.filter("COLLECTION"::equals).isPresent()) {
				nextCollections.add(type);
			} else if (typecode.isPresent()) {
				next.add(type.packageName() != null
						? new CompositeType(CompositeType.Kind.PLSQL_RECORD, type.owner(), type.packageName(),
								type.name(), type.packageName() + "." + type.name())
						: new CompositeType(CompositeType.Kind.OBJECT, type.owner(), null, type.name(), type.name()));
			}
		}
		for (Map.Entry<TypeName, CompositeType> element : elementComposites.entrySet()) {
			boolean collection = elementTypes.contains(element.getKey()) && typecodes
					.getOrDefault(element.getKey(), Optional.empty()).filter("COLLECTION"::equals).isPresent();
			if (collection) {
				nextCollections.add(element.getKey());
			} else {
				next.add(element.getValue());
			}
		}
		return new Wanted(next, nextCollections);
	}

	/**
	 * The type an attribute refers to, as the dictionary names it, or {@code null} for a scalar, a {@code REF} and a
	 * {@code %ROWTYPE}, which no synonym names.
	 */
	private static TypeName referenceOf(Dictionary.Attribute attribute, String schema) {
		if (attribute.isRef() || attribute.isXmlType()
				|| attribute.typeOwner() == null && attribute.typePackage() == null
				|| attribute.typeName() == null || attribute.typeName().endsWith("%ROWTYPE")) {
			return null;
		}
		return new TypeName(attribute.typeOwner() != null ? attribute.typeOwner() : schema, attribute.typePackage(),
				attribute.typeName());
	}

	/** The type an element is, as the dictionary names it, or {@code null}, as for an attribute. */
	private static TypeName referenceOf(Dictionary.Element element, String schema) {
		if (element == null || element.isRef() || element.isXmlType() || element.owner() == null
				&& element.packageName() == null
				|| element.name() == null || element.name().endsWith("%ROWTYPE")) {
			return null;
		}
		return new TypeName(element.owner() != null ? element.owner() : schema, element.packageName(), element.name());
	}

	private static Dictionary.Attribute behind(Dictionary.Attribute attribute, String schema,
			Map<TypeName, TypeName> behind) {
		TypeName reference = referenceOf(attribute, schema);
		TypeName real = reference == null ? null : behind.get(reference);
		return real == null ? attribute
				: new Dictionary.Attribute(attribute.position(), attribute.name(), real.name(), real.owner(),
						real.packageName(), attribute.modifier(), attribute.precision(), attribute.scale(),
						attribute.length(), attribute.charUsed());
	}

	private static Dictionary.Element behind(Dictionary.Element element, String schema, Map<TypeName, TypeName> behind) {
		TypeName reference = referenceOf(element, schema);
		TypeName real = reference == null ? null : behind.get(reference);
		return real == null ? element
				: new Dictionary.Element(real.owner(), real.packageName(), real.name(), element.modifier(),
						element.precision(), element.scale(), element.length(), element.charUsed());
	}

	/**
	 * The types behind the synonyms among {@code references} (#287). The dictionary records a type that an attribute
	 * or an element names through a synonym, {@code PUBLIC}'s or the schema's, by the synonym, and has no column that
	 * tells, as {@code ALL_ARGUMENTS} has: a reference whose typecode is not there is the sign. The typecodes are the
	 * ones read ahead anyway, so a type the dictionary records as itself costs nothing more; only those not there
	 * ask Oracle where they point, once each, with {@code NAME_RESOLVE}. One that is not a synonym stays as it is, and raises, when asked for, what it
	 * raised. Nothing here raises: a failure leaves the references as they are.
	 */
	private Map<TypeName, TypeName> behindSynonyms(Dictionary dictionary, List<TypeName> references) {
		if (references.isEmpty()) {
			return Map.of();
		}
		try {
			readTypecodes(dictionary, new HashSet<>(references));
			Map<Dictionary.ObjectName, Dictionary.SynonymOf> unknown = new LinkedHashMap<>();
			for (TypeName reference : references) {
				Dictionary.ObjectName key = synonymOf(reference);
				if (typecodes.getOrDefault(reference, Optional.empty()).isEmpty() && !synonyms.containsKey(key)) {
					unknown.put(key, reference.packageName() != null ? Dictionary.SynonymOf.PACKAGE
							: Dictionary.SynonymOf.TYPE);
				}
			}
			if (!unknown.isEmpty()) {
				Map<Dictionary.ObjectName, Dictionary.ObjectName> found = dictionary.objectsBehind(unknown);
				unknown.keySet().forEach(key -> synonyms.putIfAbsent(key, Optional.ofNullable(found.get(key))));
			}
			Map<TypeName, TypeName> behind = new HashMap<>();
			for (TypeName reference : references) {
				if (typecodes.getOrDefault(reference, Optional.empty()).isPresent()) {
					continue;
				}
				synonyms.getOrDefault(synonymOf(reference), Optional.empty())
						.ifPresent(target -> behind.put(reference, reference.packageName() != null
								? new TypeName(target.owner(), target.name(), reference.name())
								: new TypeName(target.owner(), null, target.name())));
			}
			return behind;
		} catch (RuntimeException e) {
			return Map.of();
		}
	}

	/** The object a synonym would name for {@code reference}: its package, or the type itself. */
	private static Dictionary.ObjectName synonymOf(TypeName reference) {
		return new Dictionary.ObjectName(reference.owner(),
				reference.packageName() != null ? reference.packageName() : reference.name());
	}

	/** The typecodes of {@code names} not known yet, in a query per owner and package; empty for one not there. */
	private void readTypecodes(Dictionary dictionary, Set<TypeName> names) {
		Map<List<String>, List<TypeName>> groups = new LinkedHashMap<>();
		for (TypeName name : names) {
			if (!typecodes.containsKey(name)) {
				groups.computeIfAbsent(java.util.Arrays.asList(name.owner(), name.packageName()),
						k -> new java.util.ArrayList<>()).add(name);
			}
		}
		for (List<TypeName> group : groups.values()) {
			TypeName first = group.get(0);
			Map<String, String> found = dictionary.typecodesOf(first.owner(), first.packageName(),
					group.stream().map(TypeName::name).toList());
			for (TypeName name : group) {
				typecodes.putIfAbsent(name, Optional.ofNullable(found.get(name.name())));
			}
		}
	}
}
