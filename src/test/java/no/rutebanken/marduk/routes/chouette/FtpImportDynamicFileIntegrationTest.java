package no.rutebanken.marduk.routes.chouette;

import no.rutebanken.marduk.domain.ConfigurationFtp;
import no.rutebanken.marduk.routes.importAutomatics.ImportConfigurationRouteBuilder;
import org.apache.commons.net.ftp.FTPFile;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class FtpImportDynamicFileIntegrationTest {

    @Test
    void testGetFileFromFTP_WithDynamicRegex_ShouldSelectMostRecent() {
        ConfigurationFtp config = new ConfigurationFtp();
        config.setFilename("^export_.*\\.zip");
        config.setDynamicFilename(true);
        config.setLastTimestamp(LocalDateTime.of(2023, 1, 1, 0, 0));

        // Simulation des fichiers présents sur le FTP
        FTPFile oldFile = createMockFtpFile("export_v1.xml", 2023, 10, 20);
        FTPFile oldFile2 = createMockFtpFile("export_v1.zip", 2023, 10, 21);
        FTPFile oldFile3 = createMockFtpFile("export_v0.zip", 2023, 10, 19);
        FTPFile recentFile = createMockFtpFile("export_v2.xml", 2023, 10, 25);
        FTPFile otherFile = createMockFtpFile("ignore_me.txt", 2023, 10, 26);

        FTPFile[] ftpFiles = new FTPFile[]{oldFile, oldFile2, oldFile3, recentFile, otherFile};

        Optional<FTPFile> selectedFile = ImportConfigurationRouteBuilder.selectMostRecentFile(ftpFiles, config);

        assertThat(selectedFile).isPresent();
        assertThat(selectedFile.get().getName()).isEqualTo("export_v1.zip");

        LocalDateTime selectedTimestamp = LocalDateTime.ofInstant(
                selectedFile.get().getTimestamp().toInstant(),
                selectedFile.get().getTimestamp().getTimeZone().toZoneId()
        );
        assertThat(selectedTimestamp).isAfter(config.getLastTimestamp());
    }

    @Test
    void testGetFileFromFTP_WithStaticName_ShouldMatchExact() {
        ConfigurationFtp config = new ConfigurationFtp();
        config.setFilename("exact_name.xml");
        config.setDynamicFilename(false);

        // Simulation des fichiers présents sur le FTP
        FTPFile oldFile = createMockFtpFile("exact_name.xml", 2023, 10, 10);
        FTPFile recentFile = createMockFtpFile("exact_name.xml", 2023, 10, 20);
        FTPFile otherFile = createMockFtpFile("other_name.xml", 2023, 10, 20);

        FTPFile[] ftpFiles = new FTPFile[]{oldFile, recentFile, otherFile};

        Optional<FTPFile> selectedFile = ImportConfigurationRouteBuilder.selectMostRecentFile(ftpFiles, config);

        assertThat(selectedFile).isPresent();
        assertThat(selectedFile.get().getName()).isEqualTo("exact_name.xml");
    }

    @Test
    void testSelectMostRecentFile_WithSameTimestamp_ShouldSelectGreatestName() {
        ConfigurationFtp config = new ConfigurationFtp();
        config.setFilename("^perrier_cal_correct.*\\.zip$");
        config.setDynamicFilename(true);

        FTPFile file2 = createMockFtpFile("perrier_cal_correct2.zip", 2026, 12, 6);
        FTPFile file1 = createMockFtpFile("perrier_cal_correct1.zip", 2026, 12, 6);

        // l'ordre renvoyé par le serveur ne doit pas influencer le choix
        assertThat(ImportConfigurationRouteBuilder.selectMostRecentFile(new FTPFile[]{file1, file2}, config))
                .get().extracting(FTPFile::getName).isEqualTo("perrier_cal_correct2.zip");
        assertThat(ImportConfigurationRouteBuilder.selectMostRecentFile(new FTPFile[]{file2, file1}, config))
                .get().extracting(FTPFile::getName).isEqualTo("perrier_cal_correct2.zip");
    }

    @Test
    void testSelectMostRecentFile_WithSecondPrecision_ShouldSelectMostRecent() {
        ConfigurationFtp config = new ConfigurationFtp();
        config.setFilename("^perrier_cal_correct.*\\.zip$");
        config.setDynamicFilename(true);

        // timestamps tels que renvoyés par MDTM (à la seconde)
        FTPFile newer = createMockFtpFile("perrier_cal_correct1.zip", 2026, 12, 6);
        newer.getTimestamp().set(Calendar.SECOND, 28);
        FTPFile older = createMockFtpFile("perrier_cal_correct2.zip", 2026, 12, 6);
        older.getTimestamp().set(Calendar.SECOND, 27);

        assertThat(ImportConfigurationRouteBuilder.selectMostRecentFile(new FTPFile[]{older, newer}, config))
                .get().extracting(FTPFile::getName).isEqualTo("perrier_cal_correct1.zip");
    }

    @Test
    void testSelectMostRecentFile_ShouldIgnoreDirectoriesAndMissingTimestamps() {
        ConfigurationFtp config = new ConfigurationFtp();
        config.setFilename("^export_.*");
        config.setDynamicFilename(true);

        FTPFile directory = createMockFtpFile("export_dir", 2026, 12, 7);
        directory.setType(FTPFile.DIRECTORY_TYPE);
        FTPFile noTimestamp = new FTPFile();
        noTimestamp.setName("export_unparsed.zip");
        FTPFile file = createMockFtpFile("export_v1.zip", 2026, 12, 1);

        assertThat(ImportConfigurationRouteBuilder.selectMostRecentFile(new FTPFile[]{directory, noTimestamp, file}, config))
                .get().extracting(FTPFile::getName).isEqualTo("export_v1.zip");
    }

    /**
     * Utilitaire pour créer un faux fichier FTP avec un timestamp spécifique
     */
    private FTPFile createMockFtpFile(String name, int year, int month, int day) {
        FTPFile file = new FTPFile();
        file.setName(name);
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        cal.clear();
        cal.set(year, month - 1, day, 12, 0);
        file.setTimestamp(cal);
        return file;
    }
}
