package no.rutebanken.marduk.services;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FaresImportJob(Long id, String status, String errorMessage) {
}
