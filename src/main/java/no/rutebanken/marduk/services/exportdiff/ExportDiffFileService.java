package no.rutebanken.marduk.services.exportdiff;

import no.rutebanken.marduk.domain.Provider;
import no.rutebanken.marduk.repository.CacheProviderRepository;
import no.rutebanken.marduk.services.FileSystemService;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static no.rutebanken.marduk.services.FileSystemService.TEMPLATE_EXPORT_DIFF_DIRECTORY_PREFIX;
import static no.rutebanken.marduk.services.processors.ExportDiffProcessor.DIFF_FILE_SUFFIX;

/**
 * Finds the last diff generated for each export template of a provider.
 */
@Service
public class ExportDiffFileService {

    private static final Pattern TEMPLATE_DIRECTORY = Pattern.compile(Pattern.quote(TEMPLATE_EXPORT_DIFF_DIRECTORY_PREFIX) + "(\\d+)");

    private final FileSystemService fileSystemService;
    private final CacheProviderRepository providerRepository;

    public ExportDiffFileService(FileSystemService fileSystemService, CacheProviderRepository providerRepository) {
        this.fileSystemService = fileSystemService;
        this.providerRepository = providerRepository;
    }

    /**
     * @param templateId id of the export template
     * @param fileName   name of the diff file
     */
    public record ExportDiffFile(long templateId, String fileName) {
    }

    /**
     * @return the last diff of each template of the provider having one, by template id
     */
    public List<ExportDiffFile> listDiffs(Long providerId) throws IOException {
        return listDiffFiles(providerId).stream()
                .map(file -> new ExportDiffFile(templateId(file.getParent()), file.getFileName().toString()))
                .sorted(Comparator.comparingLong(ExportDiffFile::templateId))
                .toList();
    }

    /**
     * @return null if there is no diff for this template
     */
    public File getFile(Long providerId, long templateId) throws IOException {
        return listDiffFiles(providerId).stream()
                .filter(file -> templateId(file.getParent()) == templateId)
                .map(Path::toFile)
                .findFirst()
                .orElse(null);
    }

    private static long templateId(Path templateDirectory) {
        Matcher matcher = TEMPLATE_DIRECTORY.matcher(templateDirectory.getFileName().toString());
        return matcher.matches() ? Long.parseLong(matcher.group(1)) : -1;
    }

    /**
     * Templates of a provider are all stored in its referential, so their ids cannot collide. But depending on the export,
     * CHOUETTE_REFERENTIAL is the referential of the provider (stops) or of its superspace (offer): both are searched.
     */
    private List<Path> listDiffFiles(Long providerId) throws IOException {
        List<String> referentials = Stream.of(providerRepository.getProvider(providerId), providerRepository.getMobiitiProvider(providerId))
                .map(Provider::getChouetteInfo)
                .map(chouetteInfo -> chouetteInfo.referential)
                .distinct()
                .toList();
        List<Path> files = new ArrayList<>();
        for (String referential : referentials) {
            Path directory = fileSystemService.getExportDiffDirectory(referential);
            if (Files.isDirectory(directory)) {
                try (Stream<Path> walk = Files.walk(directory, 2)) {
                    walk.filter(Files::isRegularFile)
                            .filter(file -> file.getFileName().toString().endsWith(DIFF_FILE_SUFFIX))
                            .filter(file -> templateId(file.getParent()) >= 0)
                            .forEach(files::add);
                }
            }
        }
        return files;
    }
}
