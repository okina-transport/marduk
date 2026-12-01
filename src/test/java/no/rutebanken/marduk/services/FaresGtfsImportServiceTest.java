package no.rutebanken.marduk.services;

import no.rutebanken.marduk.security.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.client.MockServerRestTemplateCustomizer;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class FaresGtfsImportServiceTest {

    private MockRestServiceServer server;
    private FaresGtfsImportService service;

    @BeforeEach
    void setUp() {
        MockServerRestTemplateCustomizer mockServer = new MockServerRestTemplateCustomizer();
        TokenService tokenService = mock(TokenService.class);
        when(tokenService.getToken()).thenReturn("token");
        service = new FaresGtfsImportService(tokenService, new RestTemplateBuilder(mockServer), "http://fares/fares-referential/fares/");
        server = mockServer.getServer();
    }

    @Test
    void getGtfsImportJob_whenJobExists_thenReturnsIt() {
        server.expect(requestTo("http://fares/fares-referential/fares/import/gtfs/jobs/42"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("provider", "mobiiti_provider"))
                .andExpect(header("Authorization", "Bearer token"))
                .andRespond(withSuccess("{\"id\":7,\"status\":\"FINISHED\",\"errorMessage\":\"1 avertissement(s).\",\"type\":\"GTFS_V1\"}",
                        MediaType.APPLICATION_JSON));

        Optional<FaresImportJob> job = service.getGtfsImportJob("mobiiti_provider", "42");

        assertThat(job).contains(new FaresImportJob(7L, "FINISHED", "1 avertissement(s)."));
        server.verify();
    }

    @Test
    void getGtfsImportJob_whenNoJob_thenEmpty() {
        server.expect(requestTo("http://fares/fares-referential/fares/import/gtfs/jobs/42")).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(service.getGtfsImportJob("mobiiti_provider", "42")).isEmpty();
    }

    @Test
    void getGtfsImportJob_whenServerError_thenThrows() {
        server.expect(requestTo("http://fares/fares-referential/fares/import/gtfs/jobs/42")).andRespond(withServerError());

        assertThatThrownBy(() -> service.getGtfsImportJob("mobiiti_provider", "42")).isInstanceOf(HttpServerErrorException.class);
    }

    @Test
    void startGtfsImport_postsTheGtfsToTheImportOfItsFaresVersion() {
        server.expect(requestTo("http://fares/fares-referential/fares/v2/import/gtfs"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("provider", "mobiiti_provider"))
                .andExpect(header("folder", "uttu-3"))
                .andExpect(header("agencyId", ""))
                .andExpect(header("Authorization", "Bearer token"))
                .andExpect(content().string(containsString("filename=\"gtfs.zip\"")))
                .andRespond(withStatus(HttpStatus.ACCEPTED));

        service.startGtfsImport(new byte[]{1, 2}, "gtfs.zip", "mobiiti_provider", "uttu-3", FaresGtfsVersion.V2);

        server.verify();
    }

    @Test
    void faresGtfsVersion_isTheVersionOfTheFaresFilesOfTheGtfs() {
        assertThat(FaresGtfsVersion.of(Set.of("stops.txt", "fare_attributes.txt", "fare_rules.txt"))).contains(FaresGtfsVersion.V1);
        assertThat(FaresGtfsVersion.of(Set.of("stops.txt", "fare_products.txt", "fare_leg_rules.txt"))).contains(FaresGtfsVersion.V2);
        assertThat(FaresGtfsVersion.of(Set.of("fare_attributes.txt", "fare_rules.txt", "fare_products.txt"))).contains(FaresGtfsVersion.V2);
        assertThat(FaresGtfsVersion.of(Set.of("stops.txt", "fare_attributes.txt"))).isEmpty();
        assertThat(FaresGtfsVersion.of(Set.of("stops.txt"))).isEmpty();
    }
}
