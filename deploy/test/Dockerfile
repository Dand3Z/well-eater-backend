# A server like the one on mikr.us: Ubuntu, systemd, nginx, Java and the MariaDB client.
FROM ubuntu:24.04
RUN apt-get update -qq \
    && DEBIAN_FRONTEND=noninteractive apt-get install -yqq --no-install-recommends \
       systemd openjdk-17-jre-headless nginx mariadb-client curl zip openssh-server > /dev/null \
    && rm -f /etc/nginx/sites-enabled/default \
    && systemctl disable ssh.socket ssh.service \
    && useradd -m wellEater
CMD ["/lib/systemd/systemd"]
