package com.digitalwallet.wallet.outbox.repository;

import com.digitalwallet.wallet.outbox.FinancialEvent;
import com.digitalwallet.wallet.outbox.entity.OutboxEvent;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Repository
public class OutboxEventRepository {

	private final EntityManager entityManager;
	private final ObjectMapper objectMapper;

	public OutboxEventRepository(EntityManager entityManager, ObjectMapper objectMapper) {
		this.entityManager = entityManager;
		this.objectMapper = objectMapper;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void append(FinancialEvent event) {
		entityManager.persist(new OutboxEvent(event, objectMapper.writeValueAsString(event)));
	}
}
