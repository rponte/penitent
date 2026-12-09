package io.github.rponte.penitent.mock.scanned;

import java.math.BigDecimal;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.mock.MockSettingsTest.Code;

/**
 * The one interface of this package, for {@code @EnablePlsqlPackages} to scan in {@code MockSettingsTest} (#395): a
 * bean made by Penitent's {@code FactoryBean}, its converter from the context's {@code PlsqlSettings}.
 */
@PlsqlPackage("FREIGHT_TYPES")
public interface ScannedCodes {
	Code codeOf(BigDecimal pId);
}
