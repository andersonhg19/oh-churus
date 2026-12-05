package com.ohchurus.auth.repository;

import com.ohchurus.auth.entity.Page;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface PageRepository extends JpaRepository<Page, Long> {

    List<Page> findAllByModuleIdOrderBySortOrderAsc(Long moduleId);
}
