#!/bin/bash
# Runs as root in the build container, with the database down: removes the build's logs and traces, and from the
# Oracle home what a running database and its tests do not use: the static libraries and objects that only relinking
# needs, the installer and its inventory, DBCA, the tools, the demos, and the parts of components this database does
# not have (Java, Spatial, interMedia, Text, OLAP, APEX, Enterprise Manager, Warehouse Builder). What is left is
# copied into the image.
set -euo pipefail
H=/u01/app/oracle/product/11.2.0/EE
rm -rf /tmp/catlogs /tmp/*.sh
rm -rf /u01/app/oracle/diag/rdbms/orcl/ORCL/{trace,incident,cdump,hm,alert,stage,sweep,metadata,metadata_pv}/* \
       /u01/app/oracle/diag/tnslsnr /u01/app/oracle/diag/clients /u01/app/oracle/admin/ORCL/adump/* \
       /u01/app/oracle/cfgtoollogs $H/rdbms/log/* $H/rdbms/audit/* $H/cfgtoollogs $H/log/*/client/* 2>/dev/null || true
find $H -name '*.a' -delete -o -name '*.o' -delete
rm -rf $H/{apex,owb,oc4j,sysman,ctx,assistants,sqldeveloper,jdk,javavm,md,ord,olap,inventory,oui,OPatch,ccr,j2ee,jdev}
rm -rf $H/{demo,relnotes,mgw,odbc,precomp,sqlj,suptools,EMStage,emcli,dv,uix,wwg,ide,clone,deinstall,diagnostics}
rm -rf $H/{install,cv,crs,css,has,racg,srvm,usm,owm,slax,timingframework,ucp,xdk,jdbc,jlib,perl,instantclient,csmig}
rm -rf $H/{dc_ocm,cdata,scheduler,rdbms/jlib,rdbms/xml/em}
# tools a test never runs, and the copies the last link left (the files ending in O)
cd $H/bin && rm -f orion orionO rman rmanO renamedg kfod proc procob wrap plshprof lxinst xmlcg xml xvm \
  dbca dbua netca netmgr emca emctl dgmgrl exp expdp imp impdp sqlldr tkprof ojvmjava loadjava dropjava \
  amdu kfed setasmgid xsl schema ./*O 2>/dev/null || true
# libraries of what the database does not have or a test does not run: backup to the cloud, OLAP, Enterprise Manager,
# the Oracle Internet Directory SDK, the clusterware's agents, ASM, ODBC, OCCI, interMedia and the heterogeneous agent
cd $H/lib && rm -f libosbws11.so liborasdk.so.11.1 liborasdkbase.so.11.1 libolapapi11.so libagfw11.so libgns11.so \
  libnmemso.so libnme*.so libagtsh.so* libsrvmhas11.so libocci.so* libcorejava.so libsqora.so* libasmclntsh11.so \
  libordim11.so clntsh.map
rm -f /etc/oratab
