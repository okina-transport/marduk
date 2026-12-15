package no.rutebanken.marduk.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FileUtilsTest {

    @Test
    void toSafeFileName() {
        assertEquals("20261214_oceane_GTFS_exporte_de_LMD_apres_modif.zip", FileUtils.toSafeFileName("20261214_oceane_GTFS_exporté_de_LMD_apres_modif.zip"));
        assertEquals("Export_Ile_de_Groix", FileUtils.toSafeFileName("Export Île de Groix"));
        assertEquals("GTFS_mobi-iti.zip", FileUtils.toSafeFileName("GTFS_mobi-iti.zip"));
        assertEquals("a_b_c_.zip", FileUtils.toSafeFileName(" a/b'c?.zip "));
        assertNull(FileUtils.toSafeFileName(null));
        assertNull(FileUtils.toSafeFileName(""));
        assertNull(FileUtils.toSafeFileName("   "));
    }
}
