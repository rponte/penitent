-- Example 8, Transactional Event Queues: the shop's events on ORDER_EVENTS, a queue of JSON messages, enqueued and
-- dequeued with DBMS_AQ. A message is enqueued or dequeued in the caller's transaction: seen by a consumer once it
-- commits, and put back when a dequeue rolls back. Each routine has a version that takes or hands back
-- DBMS_AQ.MESSAGE_PROPERTIES_T, a record of Oracle's own package, which Java maps as MessageOptions and
-- MessageProperties, named with its schema, SYS.DBMS_AQ: through the public synonym, the dictionary would say PUBLIC
-- owns the type, which Penitent does not resolve yet (https://github.com/rponte/penitent/issues/287). Mapped by
-- com.example.shop.coordination.OrderEvents. Calling DBMS_AQ from here takes EXECUTE on it granted to SHOP itself: a
-- package's privileges cannot come from a role.

CREATE OR REPLACE PACKAGE order_events_pkg AS

    -- enqueues the event; the message's id
    FUNCTION publish(p_event JSON) RETURN RAW;

    -- the same, with the delay, expiration and correlation p_options has; the rest of it is the queue's
    FUNCTION publish(p_event JSON, p_options sys.dbms_aq.message_properties_t) RETURN RAW;

    -- the next event, waiting up to p_wait_seconds for one; NULL when none came
    FUNCTION next_event(p_wait_seconds NUMBER) RETURN JSON;

    -- the same, with the message's properties; every field NULL when none came
    FUNCTION next_event(p_wait_seconds NUMBER, p_properties OUT sys.dbms_aq.message_properties_t) RETURN JSON;

END order_events_pkg;
/

CREATE OR REPLACE PACKAGE BODY order_events_pkg AS

    FUNCTION enqueued(p_event JSON, p_properties dbms_aq.message_properties_t) RETURN RAW IS
        l_options dbms_aq.enqueue_options_t;
        l_id      RAW(16);
    BEGIN
        dbms_aq.enqueue(queue_name         => 'ORDER_EVENTS',
                        enqueue_options    => l_options,
                        message_properties => p_properties,
                        payload            => p_event,
                        msgid              => l_id);
        RETURN l_id;
    END enqueued;

    FUNCTION publish(p_event JSON) RETURN RAW IS
        l_properties dbms_aq.message_properties_t;
    BEGIN
        RETURN enqueued(p_event, l_properties);
    END publish;

    FUNCTION publish(p_event JSON, p_options sys.dbms_aq.message_properties_t) RETURN RAW IS
        l_properties dbms_aq.message_properties_t;
    BEGIN
        l_properties.delay       := NVL(p_options.delay, l_properties.delay);
        l_properties.expiration  := NVL(p_options.expiration, l_properties.expiration);
        l_properties.correlation := p_options.correlation;
        RETURN enqueued(p_event, l_properties);
    END publish;

    FUNCTION next_event(p_wait_seconds NUMBER, p_properties OUT sys.dbms_aq.message_properties_t) RETURN JSON IS
        l_options    dbms_aq.dequeue_options_t;
        l_properties dbms_aq.message_properties_t;
        l_event      JSON;
        l_id         RAW(16);
        e_none_came  EXCEPTION;
        PRAGMA EXCEPTION_INIT(e_none_came, -25228);
    BEGIN
        l_options.wait := p_wait_seconds;
        dbms_aq.dequeue(queue_name         => 'ORDER_EVENTS',
                        dequeue_options    => l_options,
                        message_properties => l_properties,
                        payload            => l_event,
                        msgid              => l_id);
        p_properties := l_properties;
        RETURN l_event;
    EXCEPTION
        WHEN e_none_came THEN
            RETURN NULL;
    END next_event;

    FUNCTION next_event(p_wait_seconds NUMBER) RETURN JSON IS
        l_properties dbms_aq.message_properties_t;
    BEGIN
        RETURN next_event(p_wait_seconds, l_properties);
    END next_event;

END order_events_pkg;
/
