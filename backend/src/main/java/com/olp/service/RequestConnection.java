package com.olp.service;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionImplementor;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Gives a web request's database connection back before the request waits for another service. */
final class RequestConnection {

    private RequestConnection() {}

    /**
     * Ending the transaction is not enough in a web request. Spring keeps one Hibernate session open for the whole
     * request (open-in-view), and that session keeps its connection. This hands the connection back until the next
     * query, and forgets what was loaded so that the next transaction sees what changed meanwhile. Does nothing
     * inside a transaction or outside a web request.
     */
    static void release(EntityManagerFactory entityManagerFactory) {
        if (entityManagerFactory == null || TransactionSynchronizationManager.isActualTransactionActive()) return;
        if (TransactionSynchronizationManager.getResource(entityManagerFactory) instanceof EntityManagerHolder open) {
            open.getEntityManager().clear();
            open.getEntityManager().unwrap(SessionImplementor.class).getJdbcCoordinator().getLogicalConnection().manualDisconnect();
        }
    }
}
