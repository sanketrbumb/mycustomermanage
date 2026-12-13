package com.yourowncrm.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "stripe_webhook_events")
public class StripeWebhookEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name="event_id", nullable=false, unique=true, length=120)
    private String eventId;
    @Column(name="event_type", nullable=false, length=120)
    private String eventType;
    @Column(name="connected_account_id", length=100)
    private String connectedAccountId;
    @Column(name="processed_at", nullable=false)
    private Instant processedAt = Instant.now();

    public StripeWebhookEvent() {}
    public StripeWebhookEvent(String eventId, String eventType, String connectedAccountId) {
        this.eventId=eventId; this.eventType=eventType; this.connectedAccountId=connectedAccountId;
    }
    public Long getId(){return id;}
    public String getEventId(){return eventId;}
    public String getEventType(){return eventType;}
    public String getConnectedAccountId(){return connectedAccountId;}
    public Instant getProcessedAt(){return processedAt;}
}
