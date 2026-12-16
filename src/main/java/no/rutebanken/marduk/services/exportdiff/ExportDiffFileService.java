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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds the diff files generated for the exports of a provider.
 */
@Service
public class ExportDiffFileService {

    private final FileSystemService fileSystemService;
    private final CacheProviderRepository providerRepository;

    public ExportDiffFileService(FileSystemService fileSystemService, CacheProviderRepository providerRepository) {
        this.fileSystemService = fileSystemService;
        this.providerRepository = providerRepository;
    }

    /**
     * @return ids of the jobs having a diff, by diff type code
     */
    public Map<String, List<Long>> listJobIds(Long providerId) throws IOException {
        List<Path> files = listFiles(providerId);
        Map<String, List<Long>> jobIds = new LinkedHashMap<>();
        for (ExportDiffType type : ExportDiffType.values()) {
            Pattern pattern = Pattern.compile(Pattern.quote(type.getFileNamePrefix()) + "(\\d+)\\.csv");
            jobIds.put(type.getCode(), files.stream()
                    .map(file -> pattern.matcher(file.getFileName().toString()))
                    .filter(Matcher::matches)
                    .map(matcher -> Long.valueOf(matcher.group(1)))
                    .sorted()
                    .toList());
        }
        return jobIds;
    }

    /**
     * @return null if there is no diff for this job
     */
    public File getFile(Long providerId, ExportDiffType type, long jobId) throws IOException {
        return listFiles(providerId).stream()
                .filter(file -> file.getFileName().toString().equals(type.getFileName(jobId)))
                .map(Path::toFile)
                .findFirst()
                .orElse(null);
    }

    private List<Path> listFiles(Long providerId) throws IOException {
        // Manual stops exports are stored in the referential of the provider, other exports in its superspace referential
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
                    walk.filter(Files::isRegularFile).forEach(files::add);
                }
            }
        }
        return files;
    }
}
