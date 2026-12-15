package io.farfrontier.palemirror.visuals.genesis;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertNull;

class AuthoredAssetCatalogTest {
    @Test void everyPinnedCuratedAssetIsPresentAndByteExact() {
        assertNull(AuthoredAssetCatalog.verify());
    }
}
