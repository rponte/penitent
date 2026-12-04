-- Routines whose types are named through synonyms, as PL/SQL code usually names another schema's types (#287): the
-- dictionary records the synonym's owner and name, PUBLIC's or this schema's, not the type's.

CREATE SYNONYM PRIV_SYN_ADDRESS FOR penitent_it_core_owner.SYN_ADDRESS_T;
CREATE SYNONYM PRIV_SYN_NAMES FOR penitent_it_core_owner.SYN_NAMES_T;
CREATE SYNONYM PRIV_SYN_TYPES FOR penitent_it_core_owner.SYN_TYPES_PKG;
CREATE SYNONYM PRIV_SYN_ITEM FOR penitent_it_core_owner.SYN_ITEM_T;
-- a synonym of a synonym
CREATE SYNONYM PRIV_SYN_TYPES_AGAIN FOR PRIV_SYN_TYPES;

-- an attribute of each kind of synonym
CREATE TYPE SYN_HOLDER_T AS OBJECT
(
	PUBLIC_ADDRESS   PUB_SYN_ADDRESS,
	PRIVATE_ADDRESS  PRIV_SYN_ADDRESS,
	NAMES            PUB_SYN_NAMES
);
/

-- an element through a public synonym
CREATE TYPE SYN_ADDRESSES_T AS TABLE OF PUB_SYN_ADDRESS;
/

CREATE OR REPLACE PACKAGE FIXTURE_TYPE_SYNONYMS AS

	TYPE wrap_t IS RECORD (PUBLIC_ENTRY pub_syn_types.entry_t, PRIVATE_ENTRY priv_syn_types.entry_t);
	TYPE entries_t IS TABLE OF pub_syn_types.entry_t;

	-- a RECORD of a package
	FUNCTION public_entry(p_in pub_syn_types.entry_t, p_out OUT pub_syn_types.entry_t,
		p_in_out IN OUT pub_syn_types.entry_t) RETURN pub_syn_types.entry_t;
	FUNCTION private_entry(p_in priv_syn_types.entry_t, p_out OUT priv_syn_types.entry_t,
		p_in_out IN OUT priv_syn_types.entry_t) RETURN priv_syn_types.entry_t;
	FUNCTION entry_again(p_in priv_syn_types_again.entry_t) RETURN priv_syn_types_again.entry_t;

	-- a table's %ROWTYPE
	FUNCTION item(p_in priv_syn_item%ROWTYPE) RETURN priv_syn_item%ROWTYPE;

	-- an OBJECT
	FUNCTION public_address(p_in pub_syn_address, p_out OUT pub_syn_address) RETURN pub_syn_address;
	FUNCTION private_address(p_in priv_syn_address, p_out OUT priv_syn_address) RETURN priv_syn_address;

	-- a collection: SQL, and of a package
	FUNCTION public_names(p_in pub_syn_names, p_out OUT pub_syn_names) RETURN pub_syn_names;
	FUNCTION private_names(p_in priv_syn_names) RETURN priv_syn_names;
	FUNCTION public_entry_list(p_in pub_syn_types.entry_list_t) RETURN pub_syn_types.entry_list_t;

	-- the synonyms inside an attribute, a field and an element
	FUNCTION holder(p_in syn_holder_t) RETURN syn_holder_t;
	FUNCTION addresses(p_in syn_addresses_t) RETURN syn_addresses_t;
	FUNCTION wrap(p_in wrap_t) RETURN wrap_t;
	FUNCTION entries(p_in entries_t) RETURN entries_t;

	-- a record of Oracle's own, through its public synonym
	FUNCTION aq_properties(p_in dbms_aq.message_properties_t, p_out OUT dbms_aq.message_properties_t,
		p_in_out IN OUT dbms_aq.message_properties_t) RETURN dbms_aq.message_properties_t;

END FIXTURE_TYPE_SYNONYMS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_TYPE_SYNONYMS AS

	FUNCTION public_entry(p_in pub_syn_types.entry_t, p_out OUT pub_syn_types.entry_t,
		p_in_out IN OUT pub_syn_types.entry_t) RETURN pub_syn_types.entry_t IS
	BEGIN
		p_out := p_in;
		p_in_out.id := p_in_out.id + 1;
		RETURN p_in;
	END;

	FUNCTION private_entry(p_in priv_syn_types.entry_t, p_out OUT priv_syn_types.entry_t,
		p_in_out IN OUT priv_syn_types.entry_t) RETURN priv_syn_types.entry_t IS
	BEGIN
		p_out := p_in;
		p_in_out.id := p_in_out.id + 1;
		RETURN p_in;
	END;

	FUNCTION entry_again(p_in priv_syn_types_again.entry_t) RETURN priv_syn_types_again.entry_t IS
	BEGIN RETURN p_in; END;

	FUNCTION item(p_in priv_syn_item%ROWTYPE) RETURN priv_syn_item%ROWTYPE IS BEGIN RETURN p_in; END;

	FUNCTION public_address(p_in pub_syn_address, p_out OUT pub_syn_address) RETURN pub_syn_address IS
	BEGIN p_out := p_in; RETURN p_in; END;

	FUNCTION private_address(p_in priv_syn_address, p_out OUT priv_syn_address) RETURN priv_syn_address IS
	BEGIN p_out := p_in; RETURN p_in; END;

	FUNCTION public_names(p_in pub_syn_names, p_out OUT pub_syn_names) RETURN pub_syn_names IS
	BEGIN p_out := p_in; RETURN p_in; END;

	FUNCTION private_names(p_in priv_syn_names) RETURN priv_syn_names IS BEGIN RETURN p_in; END;

	FUNCTION public_entry_list(p_in pub_syn_types.entry_list_t) RETURN pub_syn_types.entry_list_t IS
	BEGIN RETURN p_in; END;

	FUNCTION holder(p_in syn_holder_t) RETURN syn_holder_t IS BEGIN RETURN p_in; END;
	FUNCTION addresses(p_in syn_addresses_t) RETURN syn_addresses_t IS BEGIN RETURN p_in; END;
	FUNCTION wrap(p_in wrap_t) RETURN wrap_t IS BEGIN RETURN p_in; END;
	FUNCTION entries(p_in entries_t) RETURN entries_t IS BEGIN RETURN p_in; END;

	FUNCTION aq_properties(p_in dbms_aq.message_properties_t, p_out OUT dbms_aq.message_properties_t,
		p_in_out IN OUT dbms_aq.message_properties_t) RETURN dbms_aq.message_properties_t IS
	BEGIN
		p_out := p_in;
		p_in_out.priority := p_in_out.priority + 1;
		RETURN p_in;
	END;

END FIXTURE_TYPE_SYNONYMS;
/
