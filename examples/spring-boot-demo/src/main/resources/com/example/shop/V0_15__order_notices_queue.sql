-- Example 8, a queue with several consumers: ORDER_NOTICES, a classic Advanced Queuing queue of ORDER_NOTICE_T, which
-- SHIPPING and BILLING subscribe to, each dequeuing its own copy. A message goes to the recipients its RECIPIENT_LIST
-- names, or to every subscriber when it names none. Not a Transactional Event Queue, as ORDER_EVENTS is: those refuse a
-- recipient list, ORA-24205. What ORDER_NOTICES_PKG enqueues and dequeues. Created by the migrations, with
-- AQ_ADMINISTRATOR_ROLE, as a table is.

CREATE TYPE order_notice_t AS OBJECT (
    order_id NUMBER,
    note     VARCHAR2(200)
);
/

BEGIN
    DBMS_AQADM.CREATE_QUEUE_TABLE(
        queue_table        => 'ORDER_NOTICES_QT',
        queue_payload_type => 'ORDER_NOTICE_T',
        multiple_consumers => TRUE);
    DBMS_AQADM.CREATE_QUEUE(queue_name => 'ORDER_NOTICES', queue_table => 'ORDER_NOTICES_QT');
    DBMS_AQADM.START_QUEUE(queue_name => 'ORDER_NOTICES');
    DBMS_AQADM.ADD_SUBSCRIBER(queue_name => 'ORDER_NOTICES', subscriber => SYS.AQ$_AGENT('SHIPPING', NULL, NULL));
    DBMS_AQADM.ADD_SUBSCRIBER(queue_name => 'ORDER_NOTICES', subscriber => SYS.AQ$_AGENT('BILLING', NULL, NULL));
END;
/
