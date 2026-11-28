package com.qaryati.population.service;

import com.qaryati.common.exception.ResourceNotFoundException;
import com.qaryati.population.entity.Methodology;
import com.qaryati.population.entity.PopulationRecord;
import com.qaryati.population.entity.VerificationStatus;
import com.qaryati.population.repository.PopulationRecordRepository;
import com.qaryati.village.api.VillageLookupApi;
import com.qaryati.village.api.VillageLookupResult;
import com.qaryati.village.api.VillageLookupStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PublicPopulationRecordServiceTest {
    private final PopulationRecordRepository repository = mock(PopulationRecordRepository.class);
    private final VillageLookupApi villages = mock(VillageLookupApi.class);
    private final PublicPopulationRecordService service = new PublicPopulationRecordService(repository, villages);

    @BeforeEach
    void eligibleVillage() {
        when(villages.findById(7L)).thenReturn(Optional.of(new VillageLookupResult(7L, VillageLookupStatus.VERIFIED, false)));
    }

    @Test
    void onlyMapsTheThreeApprovedFieldsAfterParentAndChildEligibilityChecks() {
        PopulationRecord record = new PopulationRecord(7L, 2022, LocalDate.of(2022, 6, 1), 1250,
                Methodology.CENSUS, 44L, "editorial note");
        when(repository.findByVillageIdAndVerificationStatus(eq(7L), eq(VerificationStatus.VERIFIED), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(record), PageRequest.of(1, 10), 21));

        var response = service.getByVillageId(7L, 1, 10);

        assertEquals(1, response.page());
        assertEquals(10, response.size());
        assertEquals(21, response.totalElements());
        assertEquals(3, response.totalPages());
        assertEquals(List.of(new com.qaryati.population.dto.PublicPopulationRecordResponse(2022,
                LocalDate.of(2022, 6, 1), 1250)), response.content());
        assertEquals(List.of("referenceYear", "referenceDate", "populationCount"),
                java.util.Arrays.stream(com.qaryati.population.dto.PublicPopulationRecordResponse.class.getRecordComponents())
                        .map(component -> component.getName()).toList());

        var pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findByVillageIdAndVerificationStatus(eq(7L), eq(VerificationStatus.VERIFIED), pageable.capture());
        assertEquals(PageRequest.of(1, 10, Sort.by(Sort.Order.desc("referenceYear"), Sort.Order.asc("id"))), pageable.getValue());
        verify(villages).findById(7L);
        verifyNoMoreInteractions(repository, villages);
    }

    @Test
    void missingOrIneligibleParentIsHiddenBeforeTheChildQuery() {
        when(villages.findById(8L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.getByVillageId(8L, 0, 20));

        for (VillageLookupStatus status : VillageLookupStatus.values()) {
            for (boolean archived : List.of(false, true)) {
                if (status == VillageLookupStatus.VERIFIED && !archived) continue;
                reset(repository);
                when(villages.findById(8L)).thenReturn(Optional.of(new VillageLookupResult(8L, status, archived)));
                assertThrows(ResourceNotFoundException.class, () -> service.getByVillageId(8L, 0, 20));
                verifyNoInteractions(repository);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
    void nonpositiveVillageIdsAreBadRequestWithoutLookupOrQuery(long villageId) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.getByVillageId(villageId, 0, 20));
        assertEquals(400, error.getStatusCode().value());
        verifyNoInteractions(villages, repository);
    }

    @Test
    void malformedPaginationIsBadRequestBeforeTheLookupOrQuery() {
        for (int[] values : List.of(new int[]{-1, 20}, new int[]{0, 0}, new int[]{0, 101})) {
            ResponseStatusException error = assertThrows(ResponseStatusException.class,
                    () -> service.getByVillageId(7L, values[0], values[1]));
            assertEquals(400, error.getStatusCode().value());
        }
        verifyNoInteractions(villages, repository);
    }
}
