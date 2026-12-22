package io.github.rponte.penitent.spring.twodatabases.legacy;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.spring.twodatabases.TwoDbItem;

/** TWO_DB_PKG on the legacy database, Oracle 12.2 (#440). */
@PlsqlPackage("TWO_DB_PKG")
public interface LegacyItems {
	int version();

	void insertItem(long pId);

	int countItems();

	TwoDbItem itemRow(long pId);

	Boolean negate(Boolean p);
}
