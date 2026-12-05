FROM alpine@sha256:69447917796609cfd4bc55d0e4989e311549510ca3c5ee4eb768e25dce5f78bc
RUN apk add --no-cache samba-server samba-common-tools
COPY smb.conf /etc/samba/smb.conf
COPY seed.sh /seed.sh
COPY fixtures /fixtures
RUN sh /seed.sh
EXPOSE 445
CMD ["smbd", "--foreground", "--no-process-group", "--debug-stdout"]
