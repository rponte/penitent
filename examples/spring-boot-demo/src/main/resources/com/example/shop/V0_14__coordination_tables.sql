-- Example 8, Oracle's packages that coordinate work across sessions: what a scheduler job writes when it runs, which
-- the tests read back. Mapped by com.example.shop.coordination.DbmsScheduler, which creates the job.

CREATE TABLE stock_reports (
    id         NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    products   NUMBER NOT NULL,
    units      NUMBER NOT NULL,
    created_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL
);

-- ORDER_EVENTS, a Transactional Event Queue of JSON messages, for a single consumer: what ORDER_EVENTS_PKG enqueues
-- and dequeues. Created by the migrations, with AQ_ADMINISTRATOR_ROLE, as a table is.
BEGIN
    DBMS_AQADM.CREATE_TRANSACTIONAL_EVENT_QUEUE(
        queue_name         => 'ORDER_EVENTS',
        multiple_consumers => FALSE,
        queue_payload_type => 'JSON');
    DBMS_AQADM.START_QUEUE(queue_name => 'ORDER_EVENTS');
END;
/
