-- Example 8, a queue with several consumers: notices on ORDER_NOTICES, for the subscribers a caller names, each
-- dequeuing its own copy by its name. Mapped by com.example.shop.messaging.OrderNotices.
--
-- The package is the bridge to RECIPIENT_LIST, a field of DBMS_AQ.MESSAGE_PROPERTIES_T: an INDEX BY of SYS.AQ$_AGENT,
-- a type Oracle evolved with ALTER TYPE, which the Oracle driver cannot describe, so Java cannot send it (#653).
-- NOTIFY takes SYS.AQ$_RECIPIENTS instead, a schema collection of the same type, which the driver sends, and copies
-- it into the field. Calling DBMS_AQ from here takes EXECUTE on it granted to SHOP itself: a package's privileges
-- cannot come from a role.

CREATE OR REPLACE PACKAGE order_notices_pkg AS

    -- enqueues p_notice for p_recipients, subscribers of ORDER_NOTICES by name, or for every subscriber when it names
    -- none; the message's id
    FUNCTION notify(p_notice order_notice_t, p_recipients sys.aq$_recipients) RETURN RAW;

    -- the next notice for p_consumer, a subscriber, in p_notice, waiting up to p_wait_seconds for one; FALSE when none
    -- came
    FUNCTION next_notice(p_consumer VARCHAR2, p_wait_seconds NUMBER, p_notice OUT order_notice_t) RETURN BOOLEAN;

END order_notices_pkg;
/

CREATE OR REPLACE PACKAGE BODY order_notices_pkg AS

    FUNCTION notify(p_notice order_notice_t, p_recipients sys.aq$_recipients) RETURN RAW IS
        l_options    dbms_aq.enqueue_options_t;
        l_properties dbms_aq.message_properties_t;
        l_id         RAW(16);
    BEGIN
        IF p_recipients IS NOT NULL THEN
            FOR i IN 1 .. p_recipients.COUNT LOOP
                l_properties.recipient_list(i) := p_recipients(i);
            END LOOP;
        END IF;
        dbms_aq.enqueue(queue_name         => 'ORDER_NOTICES',
                        enqueue_options    => l_options,
                        message_properties => l_properties,
                        payload            => p_notice,
                        msgid              => l_id);
        RETURN l_id;
    END notify;

    FUNCTION next_notice(p_consumer VARCHAR2, p_wait_seconds NUMBER, p_notice OUT order_notice_t) RETURN BOOLEAN IS
        l_options    dbms_aq.dequeue_options_t;
        l_properties dbms_aq.message_properties_t;
        l_id         RAW(16);
        e_none_came  EXCEPTION;
        PRAGMA EXCEPTION_INIT(e_none_came, -25228);
    BEGIN
        l_options.consumer_name := p_consumer;
        l_options.wait := p_wait_seconds;
        l_options.navigation := dbms_aq.first_message;
        dbms_aq.dequeue(queue_name         => 'ORDER_NOTICES',
                        dequeue_options    => l_options,
                        message_properties => l_properties,
                        payload            => p_notice,
                        msgid              => l_id);
        RETURN TRUE;
    EXCEPTION
        WHEN e_none_came THEN
            p_notice := NULL;
            RETURN FALSE;
    END next_notice;

END order_notices_pkg;
/
