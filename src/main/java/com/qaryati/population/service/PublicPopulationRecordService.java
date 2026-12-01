package com.qaryati.population.service;

import com.qaryati.common.exception.ResourceNotFoundException;
import com.qaryati.population.dto.PublicPopulationRecordPageResponse;
import com.qaryati.population.dto.PublicPopulationRecordResponse;
import com.qaryati.population.entity.PopulationRecord;
import com.qaryati.population.entity.VerificationStatus;
import com.qaryati.population.repository.PopulationRecordRepository;
import com.qaryati.village.api.VillageLookupApi;
import com.qaryati.village.api.VillageLookupStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Anonymous read model. Its eligibility must not be inferred from protected Population reads. */
@Service
@Transactional(readOnly = true)
public class PublicPopulationRecordService {
    private static final Sort PUBLIC_ORDER = Sort.by(Sort.Order.desc("referenceYear"), Sort.Order.asc("id"));

    private final PopulationRecordRepository repository;
    private final VillageLookupApi villages;

    public PublicPopulationRecordService(PopulationRecordRepository repository, VillageLookupApi villages) {
        this.repository = repository;
        this.villages = villages;
    }

    public PublicPopulationRecordPageResponse getByVillageId(Long villageId, int page, int size) {
        validVillageId(villageId);
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid pagination");
        }
        var village = villages.findById(villageId)
                .orElseThrow(() -> new ResourceNotFoundException("Village", villageId));
        if (village.archived() || village.status() != VillageLookupStatus.VERIFIED) {
            throw new ResourceNotFoundException("Village", villageId);
        }

        var result = repository.findByVillageIdAndVerificationStatus(villageId, VerificationStatus.VERIFIED,
                PageRequest.of(page, size, PUBLIC_ORDER));
        return new PublicPopulationRecordPageResponse(result.getContent().stream().map(this::response).toList(),
                page, size, result.getTotalElements(), result.getTotalPages());
    }

    private PublicPopulationRecordResponse response(PopulationRecord record) {
        return new PublicPopulationRecordResponse(record.getReferenceYear(), record.getReferenceDate(),
                record.getPopulationCount());
    }

    private void validVillageId(Long villageId) {
        if (villageId == null || villageId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Village ID must be positive");
        }
    }
}
