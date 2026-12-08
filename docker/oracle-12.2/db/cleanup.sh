#!/bin/bash
# Removes, as root, what the image does not need at runtime: the official image's tarballs, the build's logs and
# traces, and the parts of the Oracle home of components this database does not have (Java, Spatial, interMedia),
# the demos and the Perl that only catcon.pl used.
set -euo pipefail
H=/u01/app/oracle/product/12.2.0/dbhome_1
rm -rf /tmp/dbsetup /tmp/catlogs /tmp/*.log /tmp/*.sh /tmp/execemx.sql.orig /home/oracle/setup
rm -rf /u01/app/oracle/diag/rdbms/orclcdb/ORCLCDB/{trace,incident,cdump,hm,alert,stage,sweep,metadata_pv}/* \
       /u01/app/oracle/diag/tnslsnr /u01/app/oracle/admin/ORCLCDB/adump/* $H/rdbms/log/* $H/rdbms/audit/* \
       $H/cfgtoollogs $H/log/*/client/* 2>/dev/null || true
rm -rf $H/javavm $H/md $H/ord $H/demo $H/perl $H/relnotes $H/mgw $H/odbc $H/precomp $H/sysman
rm -f /u01/app/oracle/.container-initialized
yum clean all >/dev/null 2>&1 || true; rm -rf /var/cache/yum /var/log/*.log
mkdir -p /opt/penitent
