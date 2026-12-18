package com.frontline.tickets.service;

import org.springframework.stereotype.Component;

/**
 * The one shared lock for everything that changes seats: claiming and cancelling a ticket,
 * editing or deleting a ticket type, and deleting an event. Each of those runs inside
 * synchronized (inventoryLock), so only one of them can run at a time. A seat count is therefore
 * never read while the capacity is being changed or the ticket type is being removed.
 *
 * Limit: this lock lives inside one running copy of the app (one JVM). Two copies behind a load
 * balancer would each have their own lock, so they would need a database lock or unique
 * constraint instead. See Known limits in the README.
 */
@Component
public class InventoryLock {
}
