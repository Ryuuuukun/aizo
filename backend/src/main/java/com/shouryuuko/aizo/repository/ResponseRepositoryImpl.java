package com.shouryuuko.aizo.repository;

import com.shouryuuko.aizo.dto.response.IpStatsResponse;
import com.shouryuuko.aizo.entity.RequestLog;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import lombok.RequiredArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@RequiredArgsConstructor
public class ResponseRepositoryImpl implements ResponseRepositoryCustom {

    private final EntityManager entityManager;

    @Override
    public List<IpStatsResponse> findTopIps(LocalDateTime startDate, LocalDateTime endDate, int limit) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<IpStatsResponse> query = cb.createQuery(IpStatsResponse.class);
        Root<RequestLog> root = query.from(RequestLog.class);

        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.isNotNull(root.get("ip")));

        if (startDate != null) {
            predicates.add(cb.greaterThanOrEqualTo(root.get("date"), startDate));
        }
        if (endDate != null) {
            predicates.add(cb.lessThanOrEqualTo(root.get("date"), endDate));
        }

        Expression<Long> countExpr = cb.count(root);

        query.select(cb.construct(IpStatsResponse.class, root.get("ip"), countExpr))
                .where(predicates.toArray(new Predicate[0]))
                .groupBy(root.get("ip"))
                .orderBy(cb.desc(countExpr));

        return entityManager.createQuery(query)
                .setMaxResults(limit)
                .getResultList();
    }
}