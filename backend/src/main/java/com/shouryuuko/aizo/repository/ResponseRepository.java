package com.shouryuuko.aizo.repository;

import com.shouryuuko.aizo.entity.RequestLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ResponseRepository extends JpaRepository<RequestLog, Long>, ResponseRepositoryCustom {
}