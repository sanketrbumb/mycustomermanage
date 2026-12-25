package com.yourowncrm.repository;

import com.yourowncrm.model.VisitNoteType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VisitNoteTypeRepository extends JpaRepository<VisitNoteType, String> {
    List<VisitNoteType> findAllByActiveTrueOrderBySortOrderAscNameAsc();
    List<VisitNoteType> findAllByOrderBySortOrderAscNameAsc();
}
