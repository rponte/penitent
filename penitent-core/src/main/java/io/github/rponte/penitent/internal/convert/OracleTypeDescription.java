package io.github.rponte.penitent.internal.convert;

/**
 * A type as the dictionary describes it, one sealed family (decision 0002, #611): a leaf, a scalar's
 * {@link OracleScalar}, or a node of the tree, a {@link CompositeType}, an OBJECT, a package RECORD or a
 * {@code %ROWTYPE}, or a {@link CollectionType}, which holds one of them. Whoever uses one tells them apart by its
 * class, not by which of its fields is {@code null}.
 */
public sealed interface OracleTypeDescription permits OracleScalar, CompositeType, CollectionType {
}
