package io.github.yulbax.erkin

import io.github.yulbax.erkin.catalog.BUILT_IN_CATALOG
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogCodec

internal val builtInCatalog: Catalog = requireNotNull(CatalogCodec.decode(BUILT_IN_CATALOG))
