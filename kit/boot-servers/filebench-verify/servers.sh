#!/bin/bash
# SFTP · SSH(22, 2222) · FTP · FTPS(21) · 텔넷(23) 테스트 서버를 이 리눅스에 띄운다. 버려도 되는 컨테이너에서 root 로만 쓴다(계정 · /etc/hosts · 서버 설정을 바꾼다).
# 쓰는 법: servers.sh start | reset | stop      reset 은 계정 폴더를 처음 모양으로 돌린다(예제마다 부른다)
# 필요한 패키지: openssh-server vsftpd inetutils-telnetd xinetd sudo openssl
set -euo pipefail
export LC_ALL=C.UTF-8
DIR=/var/tmp/filebench-servers
HOME_DIR=/home/batch
USER_NAME=batch
PASSWORD=${SERVER_PASSWORD:-batch1234!}
HOSTS="sftp.example.com ftp.example.com was01.example.com was02.example.com legacy.example.com"

reset() {
  rm -rf "${HOME_DIR:?}"/*
  mkdir -p $HOME_DIR/{recv/backup,send,bin,log,app}
  printf '부품번호,부품명,수량\nBRK-1001,브레이크 패드,120\nFLT-20,오일 필터,35\n' > $HOME_DIR/recv/parts_20260301.csv
  printf '부품번호,부품명,수량\nBRK-1001,브레이크 패드,80\n' > $HOME_DIR/recv/parts_20260302.csv
  printf '부품번호,부품명,수량\n범퍼,1\n' | iconv -f UTF-8 -t CP949 > $HOME_DIR/recv/부품_20260302.csv
  printf 'ORD-1,BRK-1001,2\nORD-2,FLT-20,1\n' > $HOME_DIR/recv/orders_20260302.txt
  : > $HOME_DIR/recv/orders_20260302.txt.done
  printf 'ORD-3,WPR-7,4\n' > $HOME_DIR/recv/orders_20260303.txt
  : > $HOME_DIR/recv/empty_20260302.csv
  printf '2026-03-02 01:00:00 INFO  시작\n2026-03-02 01:00:03 ERROR 부품번호 없음: FLT-99\n2026-03-02 01:00:05 WARN  느린 쿼리 1200ms\n2026-03-02 01:00:09 ERROR DB 연결 끊김\n2026-03-02 01:00:10 INFO  끝\n' > $HOME_DIR/log/app.log
  printf '#!/bin/bash\n# 쓰는 법: load.sh 날짜\nif [ -z "$1" ]; then\n  echo "날짜가 없습니다" >&2\n  exit 2\nfi\necho "[$1] 적재 시작"\necho "[$1] 120건 적재"\nexit 0\n' > $HOME_DIR/bin/load.sh
  printf '#!/bin/bash\necho "적재 시작"\necho "ORA-00001: 무결성 제약 조건에 위배됩니다" >&2\nexit 1\n' > $HOME_DIR/bin/fail.sh
  printf '#!/bin/bash\nfor i in 1 2 3; do\n  echo "진행 $i/3"\n  sleep 0.3\ndone\necho "끝"\n' > $HOME_DIR/bin/slow.sh
  printf '#!/bin/bash\nread -r -p "계속할까요? (y/n) " answer\nif [ "$answer" = y ]; then echo "진행합니다"; else echo "멈춥니다"; exit 3; fi\n' > $HOME_DIR/bin/ask.sh
  printf 'app.name=parts\napp.port=8080\n' > $HOME_DIR/app/app.properties
  chmod +x $HOME_DIR/bin/*.sh
  find $HOME_DIR -mindepth 1 -exec touch -d '2026-03-02 02:00:00' {} +
  touch -d '2026-03-01 02:00:00' $HOME_DIR/recv/parts_20260301.csv
  chown -R $USER_NAME:$USER_NAME $HOME_DIR
}

stop() {
  for f in $DIR/*.pid; do [ -s "$f" ] && kill "$(cat "$f")" 2>/dev/null || true; done
  pkill -x vsftpd || true
  pkill -x xinetd || true
}

start() {
  mkdir -p $DIR /run/sshd /var/run/vsftpd/empty
  id $USER_NAME >/dev/null 2>&1 || useradd -m -s /bin/bash $USER_NAME
  echo "$USER_NAME:$PASSWORD" | chpasswd
  printf "PS1='[batch@was01 ~]\$ '\nexport LANG=C.UTF-8\n" > $HOME_DIR/.bash_profile
  cp $HOME_DIR/.bash_profile $HOME_DIR/.bashrc
  touch $HOME_DIR/.hushlogin
  echo "$USER_NAME ALL=(ALL) ALL" > /etc/sudoers.d/$USER_NAME
  chmod 440 /etc/sudoers.d/$USER_NAME
  grep -q was01.example.com /etc/hosts || echo "127.0.0.1 $HOSTS" >> /etc/hosts
  [ -s $DIR/host_key ] || ssh-keygen -q -t ed25519 -N '' -f $DIR/host_key
  [ -s $DIR/batch_key ] || ssh-keygen -q -t ed25519 -N '' -C batch -f $DIR/batch_key
  mkdir -p $HOME_DIR/.ssh
  cp $DIR/batch_key.pub $HOME_DIR/.ssh/authorized_keys
  chmod 700 $HOME_DIR/.ssh; chmod 600 $HOME_DIR/.ssh/authorized_keys
  : > $DIR/known_hosts
  for h in $HOSTS; do echo "$h $(cut -d' ' -f1,2 $DIR/host_key.pub)" >> $DIR/known_hosts; done
  echo "[was01.example.com]:2222 $(cut -d' ' -f1,2 $DIR/host_key.pub)" >> $DIR/known_hosts
  cat > $DIR/sshd_config <<C
Port 22
Port 2222
HostKey $DIR/host_key
PidFile $DIR/sshd.pid
UsePAM yes
PasswordAuthentication yes
KbdInteractiveAuthentication no
AllowUsers $USER_NAME
AllowTcpForwarding yes
PrintMotd no
PrintLastLog no
MaxStartups 100
Subsystem sftp internal-sftp
C
  /usr/sbin/sshd -f $DIR/sshd_config
  [ -s $DIR/ftp.pem ] || openssl req -x509 -newkey rsa:2048 -nodes -days 3650 -subj /CN=ftp.example.com -addext subjectAltName=DNS:ftp.example.com -keyout $DIR/ftp.pem -out $DIR/ftp.crt 2>/dev/null
  grep -q CERTIFICATE $DIR/ftp.pem || cat $DIR/ftp.crt >> $DIR/ftp.pem
  cat > $DIR/vsftpd.conf <<C
listen=YES
background=YES
anonymous_enable=NO
local_enable=YES
write_enable=YES
utf8_filesystem=YES
pasv_min_port=40000
pasv_max_port=40100
ssl_enable=YES
force_local_logins_ssl=NO
force_local_data_ssl=NO
require_ssl_reuse=NO
rsa_cert_file=$DIR/ftp.pem
rsa_private_key_file=$DIR/ftp.pem
mdtm_write=YES
use_localtime=YES
C
  vsftpd $DIR/vsftpd.conf
  cat > $DIR/xinetd.conf <<C
service telnet
{
  type = UNLISTED
  port = 23
  socket_type = stream
  protocol = tcp
  wait = no
  user = root
  server = /usr/sbin/telnetd
  server_args = -h
  instances = 50
  disable = no
}
C
  xinetd -f $DIR/xinetd.conf -pidfile $DIR/xinetd.pid
  chown -R $USER_NAME:$USER_NAME $HOME_DIR
  reset
}

case ${1:-} in start) stop; start;; reset) reset;; stop) stop;; *) echo "start | reset | stop"; exit 2;; esac
