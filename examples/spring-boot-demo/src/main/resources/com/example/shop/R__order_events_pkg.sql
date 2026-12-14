-- Example 8, Transactional Event Queues: the shop's events on ORDER_EVENTS, a queue of JSON messages, enqueued and
-- dequeued with DBMS_AQ. Callers send and read ORDER_EVENT_T, a record; the package writes it as the JSON document
-- the queue holds, with JSON_OBJECT, and reads it back with JSON_VALUE, so the document's format stays here. A
-- message is enqueued or dequeued in the caller's transaction: seen by a consumer once it commits, and put back when
-- a dequeue rolls back. Each routine has a version that takes or hands back DBMS_AQ.MESSAGE_PROPERTIES_T, a record
-- of Oracle's own package, which Java maps as MessageOptions and MessageProperties, named as PL/SQL names it,
-- through the public synonym. Mapped by com.example.shop.messaging.OrderEvents. Calling DBMS_AQ from here takes
-- EXECUTE on it granted to SHOP itself: a package's privileges cannot come from a role.

CREATE OR REPLACE PACKAGE order_events_pkg AS

    -- the shop's event; the queue holds it as {"type":"ORDER_PAID","orderId":81}
    TYPE order_event_t IS RECORD (
        type     VARCHAR2(30),
        order_id NUMBER
    );

    -- enqueues the event as JSON; the message's id
    FUNCTION publish(p_event order_event_t) RETURN RAW;

    -- the same, with the delay, expiration and correlation p_options has; the rest of it is the queue's
    FUNCTION publish(p_event order_event_t, p_options dbms_aq.message_properties_t) RETURN RAW;

    -- the next event in p_event, waiting up to p_wait_seconds for one; FALSE when none came, as a RECORD cannot be
    -- NULL
    FUNCTION next_event(p_wait_seconds NUMBER, p_event OUT order_event_t) RETURN BOOLEAN;

    -- the same, with the message's properties; every field NULL when none came
    FUNCTION next_event(p_wait_seconds NUMBER, p_event OUT order_event_t,
                        p_properties OUT dbms_aq.message_properties_t) RETURN BOOLEAN;

END order_events_pkg;
/

CREATE OR REPLACE PACKAGE BODY order_events_pkg AS

    FUNCTION enqueued(p_event order_event_t, p_properties dbms_aq.message_properties_t) RETURN RAW IS
        l_options dbms_aq.enqueue_options_t;
        l_id      RAW(16);
    BEGIN
        dbms_aq.enqueue(queue_name         => 'ORDER_EVENTS',
                        enqueue_options    => l_options,
                        message_properties => p_properties,
                        payload            => JSON_OBJECT('type' VALUE p_event.type,
                                                          'orderId' VALUE p_event.order_id RETURNING JSON),
                        msgid              => l_id);
        RETURN l_id;
    END enqueued;

    FUNCTION publish(p_event order_event_t) RETURN RAW IS
        l_properties dbms_aq.message_properties_t;
    BEGIN
        RETURN enqueued(p_event, l_properties);
    END publish;

    FUNCTION publish(p_event order_event_t, p_options dbms_aq.message_properties_t) RETURN RAW IS
        l_properties dbms_aq.message_properties_t;
    BEGIN
        -- DELAY and EXPIRATION are NOT NULL, so Penitent never sends them NULL: an NVL here would be answered from the
        -- declaration, not from the value, on 12.2
        l_properties.delay       := p_options.delay;
        l_properties.expiration  := p_options.expiration;
        l_properties.correlation := p_options.correlation;
        RETURN enqueued(p_event, l_properties);
    END publish;

    FUNCTION next_event(p_wait_seconds NUMBER, p_event OUT order_event_t,
                        p_properties OUT dbms_aq.message_properties_t) RETURN BOOLEAN IS
        l_options    dbms_aq.dequeue_options_t;
        l_properties dbms_aq.message_properties_t;
        l_document   JSON;
        l_id         RAW(16);
        e_none_came  EXCEPTION;
        PRAGMA EXCEPTION_INIT(e_none_came, -25228);
    BEGIN
        l_options.wait := p_wait_seconds;
        dbms_aq.dequeue(queue_name         => 'ORDER_EVENTS',
                        dequeue_options    => l_options,
                        message_properties => l_properties,
                        payload            => l_document,
                        msgid              => l_id);
        p_event.type     := JSON_VALUE(l_document, '$.type');
        p_event.order_id := JSON_VALUE(l_document, '$.orderId' RETURNING NUMBER);
        p_properties     := l_properties;
        RETURN TRUE;
    EXCEPTION
        WHEN e_none_came THEN
            RETURN FALSE;
    END next_event;

    FUNCTION next_event(p_wait_seconds NUMBER, p_event OUT order_event_t) RETURN BOOLEAN IS
        l_properties dbms_aq.message_properties_t;
    BEGIN
        RETURN next_event(p_wait_seconds, p_event, l_properties);
    END next_event;

END order_events_pkg;
/
