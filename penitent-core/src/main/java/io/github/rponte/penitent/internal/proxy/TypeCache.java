package io.github.rponte.penitent.internal.proxy;

import java.sql.Connection;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.internal.Caches;
import io.github.rponte.penitent.internal.binding.CursorBinding;
import io.github.rponte.penitent.internal.binding.EmptyRecord;
import io.github.rponte.penitent.internal.binding.TypeBinding;
import io.github.rponte.penitent.internal.metadata.BlockMetadata;
import io.github.rponte.penitent.internal.metadata.CollectionType;
import io.github.rponte.penitent.internal.metadata.CompositeType;
import io.github.rponte.penitent.internal.metadata.Dictionary;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata;
import io.github.rponte.penitent.internal.metadata.TypeDescriptions;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;
import io.github.rponte.penitent.internal.convert.Where;

/**
 * What a proxy has learned about the types it carries: composites, collections, the types a block
 * declares and the cursors it reads, each looked up once and then reused.
 *
 * <p>Per instance, not static: a static cache is per-classloader state, the same trap that already
 * forced {@code forkCount=1} in the PL/SQL coverage setup.
 */
final class TypeCache {

	private final PlsqlConverters converters;
	/** The types described, which the bindings, the collections and the validation read (#169). */
	private final TypeDescriptions descriptions;

	/** {@code FOLLOW_SYNONYMS_ON_ERROR}, for every dictionary this proxy reads. */
	private final boolean followSynonyms;

	private final ConcurrentMap<BindingKey, TypeBinding> bindings = new ConcurrentHashMap<>();

	/**
	 * A binding's key: the Java class and the type it binds. It was the class's name and the type's bind name, joined
	 * on every call that bound an object (#577).
	 */
	private record BindingKey(Class<?> javaType, CompositeType type) {
	}
	private final ConcurrentMap<String, CollectionType> collectionTypes = new ConcurrentHashMap<>();
	private final ConcurrentMap<String, BlockMetadata.DeclaredType> declaredTypes = new ConcurrentHashMap<>();
	private final ConcurrentMap<Class<?>, CursorBinding> cursors = new ConcurrentHashMap<>();
	/** The RECORDs of NULL fields sent for a null element, by type; empty for an OBJECT (#368). */
	private final ConcurrentMap<String, java.util.Optional<EmptyRecord>> emptyRecords = new ConcurrentHashMap<>();
	/**
	 * The packages whose routines this proxy read, whose arguments may name the columns of another package's cursor
	 * before 19c (#382): see {@link Dictionary#namedAlsoBy}.
	 */
	private final java.util.Set<Dictionary.ObjectName> namers = ConcurrentHashMap.newKeySet();
	/** The methods whose types were checked all the way down, on a first call or by validate (#178). */
	private final java.util.Set<java.lang.reflect.Method> checked = ConcurrentHashMap.newKeySet();

	TypeCache(PlsqlConverters converters, boolean followSynonyms, boolean checkNotNull) {
		this.converters = converters;
		this.followSynonyms = followSynonyms;
		this.descriptions = new TypeDescriptions(checkNotNull);
	}

	/** The dictionary, read on {@code connection}, following synonyms on error as the settings say (#394). */
	Dictionary dictionary(Connection connection) {
		Dictionary dictionary = new Dictionary(connection, followSynonyms);
		namers.forEach(namer -> dictionary.namedAlsoBy(namer.owner(), namer.name()));
		return dictionary;
	}

	/**
	 * Lets the arguments of {@code packageName}'s routines name another package's cursor's columns in what this proxy
	 * describes from now on (#382).
	 */
	void namedAlsoBy(String owner, String packageName) {
		if (owner != null && packageName != null) {
			namers.add(new Dictionary.ObjectName(owner, packageName));
		}
	}

	/** The types this proxy has described. */
	TypeDescriptions descriptions() {
		return descriptions;
	}

	/** The converters of the whole interface. */
	PlsqlConverters converters() {
		return converters;
	}

	TypeBinding binding(Class<?> javaType, CompositeType type, Connection connection) {
		BindingKey key = new BindingKey(javaType, type);
		TypeBinding binding = bindings.get(key);
		if (binding == null) {
			binding = Caches.get(bindings, key,
					k -> TypeBinding.of(descriptions, dictionary(connection), javaType, type, converters));
		}
		// a RECORD the database cannot describe, refused before the call, sent or read (#478)
		binding.requireDescribable(connection);
		return binding;
	}

	/**
	 * Fails if {@code type}, a record sent {@code null} as {@code where}, as one of {@code NULL} fields, has a
	 * {@code NOT NULL} field (#436); nothing for no type, or one that is not a package RECORD.
	 */
	void requireNullable(CompositeType type, Where where, Connection connection) {
		if (type == null) {
			return;
		}
		List<String> candidates = descriptions.notNullCandidates(type, dictionary(connection));
		TypeBinding.requireRecordNullable(where, type, descriptions.notNullFields(type, candidates, connection));
	}

	/**
	 * The {@code Struct} of {@code type} with every field {@code NULL}, sent for a {@code null} element of a collection
	 * of RECORDs; {@code null} for no type, a scalar's, and for an OBJECT, which PL/SQL holds as {@code NULL} itself.
	 */
	java.sql.Struct emptyRecord(CompositeType type, Connection connection) throws java.sql.SQLException {
		if (type == null) {
			return null;
		}
		java.util.Optional<EmptyRecord> empty = Caches.get(emptyRecords, type.qualifiedBindName(),
				k -> java.util.Optional.ofNullable(EmptyRecord.of(descriptions, dictionary(connection), type)));
		return empty.isPresent() ? empty.get().toStruct(connection) : null;
	}

	/**
	 * The collection type, with what it holds, from the dictionary and cached.
	 *
	 * <p>A {@code @PlsqlType} on the element class is no longer needed here: the dictionary
	 * answers for schema-level and package-level collections, with an OBJECT, RECORD or
	 * {@code %ROWTYPE} element. If the annotation is present and disagrees, it fails: that
	 * signals the wrong class for the collection, not a name to be honored.
	 */
	CollectionType collectionType(Argument collection, String schema, Connection connection) {
		String key = collection.ownerOr(schema) + "." + collection.typeName() + "." + collection.typeSubname();
		return Caches.get(collectionTypes, key,
				k -> RoutineMetadata.collectionTypeOf(descriptions, dictionary(connection), collection, schema));
	}

	/** A type a block declares, resolved in {@code schema}. */
	BlockMetadata.DeclaredType declaredType(String schema, String declared, Connection connection) {
		return Caches.get(declaredTypes, schema + "|" + declared,
				k -> BlockMetadata.declaredType(descriptions, dictionary(connection), schema, declared));
	}

	/** Whether {@code method}'s types were checked, since they were last read. */
	boolean checked(java.lang.reflect.Method method) {
		return checked.contains(method);
	}

	/** {@code method}'s types were checked: a failure leaves it unmarked, so that the next call checks them again. */
	void markChecked(java.lang.reflect.Method method) {
		checked.add(method);
	}

	/** {@code method}'s types are to be checked again, as after its routine was described again. */
	void uncheck(java.lang.reflect.Method method) {
		checked.remove(method);
	}

	/** Forgets every type it read, after one changed in the database: the next use reads them again. */
	void clear() {
		checked.clear();
		bindings.clear();
		descriptions.clear();
		collectionTypes.clear();
		declaredTypes.clear();
		cursors.clear();
		emptyRecords.clear();
	}

	/** How to read a cursor whose rows become {@code elementType}. */
	CursorBinding cursor(Class<?> elementType) {
		return cursors.computeIfAbsent(elementType, t -> CursorBinding.of(t, converters, this::binding));
	}
}
