-- Phase 5: remember which trace an event belongs to. The event is saved by the request (or listener)
-- but sent to Kafka later by the outbox publisher on another thread, which knows nothing about that
-- trace. Keeping the W3C "traceparent" here lets the publisher continue the same trace, so one
-- booking shows up in Zipkin as one trace across every service.
-- NULL for events saved before this migration and for events created outside a traced request
-- (e.g. the hold expiry job); those simply start a new trace when sent.
ALTER TABLE outbox_events ADD COLUMN trace_parent VARCHAR(55) NULL;
