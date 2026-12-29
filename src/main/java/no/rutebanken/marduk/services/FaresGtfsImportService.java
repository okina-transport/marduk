package no.rutebanken.marduk.services;

import no.rutebanken.marduk.security.TokenService;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.Optional;

@Service
public class FaresGtfsImportService {
    private static final Logger log = LoggerFactory.getLogger(FaresGtfsImportService.class);

    private static final String HEADER_PROVIDER = "provider";
    private static final String HEADER_FOLDER = "folder";
    private static final String HEADER_AGENCY_ID = "agencyId";

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration READ_TIMEOUT = Duration.ofMinutes(2);

    private final TokenService tokenService;
    private final RestTemplate restTemplate;
    private final String faresUrl;

    public FaresGtfsImportService(TokenService tokenService, RestTemplateBuilder restTemplateBuilder, @Value("${fares.url}") String faresUrl) {
        this.tokenService = tokenService;
        this.restTemplate = restTemplateBuilder.connectTimeout(CONNECT_TIMEOUT).readTimeout(READ_TIMEOUT).build();
        this.faresUrl = Strings.CS.removeEnd(faresUrl, "/");
    }

    public Optional<FaresImportJob> getGtfsImportJob(String provider, String folder) {
        HttpHeaders headers = authorizationHeaders();
        headers.set(HEADER_PROVIDER, provider);
        try {
            return Optional.ofNullable(restTemplate.exchange(faresUrl + "/import/gtfs/jobs/{folder}", HttpMethod.GET, new HttpEntity<>(headers),
                    FaresImportJob.class, folder).getBody());
        } catch (HttpClientErrorException.NotFound e) {
            log.warn("No GTFS fares import job of folder {} for {} at {}", folder, provider, faresUrl);
            return Optional.empty();
        }
    }

    public void startGtfsImport(byte[] gtfsZip, String fileName, String provider, String folder, FaresGtfsVersion version) {
        HttpHeaders headers = authorizationHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.set(HEADER_PROVIDER, provider);
        headers.set(HEADER_FOLDER, folder);
        headers.set(HEADER_AGENCY_ID, "");

        LinkedMultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(gtfsZip) {
            @Override
            public String getFilename() {
                return StringUtils.defaultIfBlank(fileName, "file.zip");
            }
        });
        restTemplate.postForEntity(faresUrl + version.getImportPath(), new HttpEntity<>(body, headers), Void.class);
    }

    private HttpHeaders authorizationHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + tokenService.getToken());
        return headers;
    }
}
