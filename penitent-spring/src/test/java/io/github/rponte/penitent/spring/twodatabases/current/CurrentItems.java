package io.github.rponte.penitent.spring.twodatabases.current;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.spring.twodatabases.TwoDbItem;

/** TWO_DB_PKG on the current database, Oracle AI Database 26ai (#440). */
@PlsqlPackage("TWO_DB_PKG")
public interface CurrentItems {
	int version();

	void insertItem(long pId);

	int countItems();

	TwoDbItem itemRow(long pId);

	Boolean negate(Boolean p);
}
