# Oracle Database 11.2.0.4 EE, in the character set CHARSET, with the database already created and open on start, for
# Penitent's tests.
# The base is a root filesystem exported as one layer: Oracle Linux 7 slim, with the Oracle home and the database that
# build.sh created and slimmed. See ../README.md.
ARG ROOTFS=penitent-oracle-rootfs:11.2.0.4
FROM ${ROOTFS}
ARG CHARSET=AL32UTF8
LABEL org.opencontainers.image.source="https://github.com/rponte/penitent" \
      org.opencontainers.image.description="Oracle Database 11.2.0.4 EE, ${CHARSET}, slim, prebuilt, for Penitent's tests only" \
      org.opencontainers.image.title="penitent-oracle" \
      io.github.rponte.penitent.oracle.charset="${CHARSET}"
ADD --checksum=sha256:c5b0666b4cb676901f90dfcb37106783c5fe2077b04590973b885950611b30ee --chmod=755 \
    https://github.com/krallin/tini/releases/download/v0.19.0/tini-static-amd64 /usr/local/bin/tini
COPY --chown=oracle:oinstall run.sh healthcheck.sh /opt/penitent/
COPY --chown=oracle:oinstall listener.ora sqlnet.ora tnsnames.ora /u01/app/oracle/product/11.2.0/EE/network/admin/
ENV ORACLE_BASE=/u01/app/oracle \
    ORACLE_HOME=/u01/app/oracle/product/11.2.0/EE \
    ORACLE_SID=ORCL \
    PENITENT_ORACLE_CHARSET=${CHARSET} \
    PATH=/u01/app/oracle/product/11.2.0/EE/bin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
USER oracle
WORKDIR /home/oracle
EXPOSE 1521
HEALTHCHECK --interval=5s --timeout=10s --start-period=10s --retries=3 CMD ["/opt/penitent/healthcheck.sh"]
ENTRYPOINT ["/usr/local/bin/tini", "--"]
CMD ["/opt/penitent/run.sh"]
