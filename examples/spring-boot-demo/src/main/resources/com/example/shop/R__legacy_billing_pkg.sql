-- Example 17, the rules that keep a call the same on every machine: an older system's billing, as its packages
-- often are, with numbers and dates where the Java code keeps them as text, and a date it takes and gives as a text
-- of its own format. Mapped by com.example.shop.determinism.LegacyBilling.

CREATE OR REPLACE PACKAGE legacy_billing_pkg AS

    -- the amount with the fee, a percentage
    FUNCTION total_with_fee(p_amount NUMBER, p_fee_percent NUMBER) RETURN NUMBER;

    -- each of p_count equal installments, to the cent
    FUNCTION installment(p_total NUMBER, p_count PLS_INTEGER) RETURN NUMBER;

    -- the day an invoice issued on p_issued is due
    FUNCTION due_date(p_issued DATE, p_days PLS_INTEGER) RETURN DATE;

    -- the same, as the older system keeps its dates: a text, DD/MM/YYYY, both ways
    FUNCTION due_date_text(p_issued VARCHAR2, p_days PLS_INTEGER) RETURN VARCHAR2;

    -- the amount as a text, as the routine's own TO_CHAR writes it: by the session's NLS settings
    FUNCTION amount_as_text(p_amount NUMBER) RETURN VARCHAR2;

    -- the days of the year, 365 or 366
    FUNCTION days_in_year(p_year NUMBER) RETURN NUMBER;

END legacy_billing_pkg;
/

CREATE OR REPLACE PACKAGE BODY legacy_billing_pkg AS

    FUNCTION total_with_fee(p_amount NUMBER, p_fee_percent NUMBER) RETURN NUMBER IS
    BEGIN
        RETURN p_amount * (1 + p_fee_percent / 100);
    END total_with_fee;

    FUNCTION installment(p_total NUMBER, p_count PLS_INTEGER) RETURN NUMBER IS
    BEGIN
        RETURN ROUND(p_total / p_count, 2);
    END installment;

    FUNCTION due_date(p_issued DATE, p_days PLS_INTEGER) RETURN DATE IS
    BEGIN
        RETURN p_issued + p_days;
    END due_date;

    FUNCTION due_date_text(p_issued VARCHAR2, p_days PLS_INTEGER) RETURN VARCHAR2 IS
    BEGIN
        RETURN TO_CHAR(TO_DATE(p_issued, 'DD/MM/YYYY') + p_days, 'DD/MM/YYYY');
    END due_date_text;

    FUNCTION amount_as_text(p_amount NUMBER) RETURN VARCHAR2 IS
    BEGIN
        RETURN TO_CHAR(p_amount);
    END amount_as_text;

    FUNCTION days_in_year(p_year NUMBER) RETURN NUMBER IS
    BEGIN
        RETURN TO_DATE((p_year + 1) || '-01-01', 'YYYY-MM-DD') - TO_DATE(p_year || '-01-01', 'YYYY-MM-DD');
    END days_in_year;

END legacy_billing_pkg;
/
