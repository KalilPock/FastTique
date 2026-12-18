# Provisionamento OCI — Checklist passo a passo

Checklist para provisionar a VM ARM64 (Always Free) que hospeda o backend
FastTique com Docker Compose + Caddy. Execute uma vez, antes do primeiro deploy
(`docs/deploy-runbook.md`).

> Convenções usadas abaixo: região `sa-saopaulo-1`, domínio
> `api.fasttique.com.br`, usuário de deploy `fasttique`, diretório
> `/opt/fasttique`. Ajuste aos seus valores.

## 0. Pré-requisitos

- [ ] Conta OCI com acesso ao **Always Free**.
- [ ] Chave SSH pública/privada do responsável pelo deploy.
- [ ] Domínio com acesso ao DNS (A record).
- [ ] Credenciais Mercado Pago de produção (T012 concluído e aprovado).
- [ ] Chave Brevo de produção.
- [ ] Repositório no GitHub e permissão para configurar Actions/Secrets.

## 1. Rede (VCN)

- [ ] Criar VCN com CIDR `10.0.0.0/16` (ou usar a VCN default).
- [ ] Criar/confirmar subnet pública na região/AD desejada.
- [ ] Internet Gateway associado à subnet.
- [ ] Route table da subnet pública com rota `0.0.0.0/0` → Internet Gateway.
- [ ] Security List ou NSG de ingress:

| Porta | Protocolo | Origem | Uso |
|---|---|---|---|
| 22 | TCP | IP do operador (não `0.0.0.0/0`) | SSH |
| 80 | TCP | `0.0.0.0/0` | ACME HTTP-01 / redirect HTTPS |
| 443 | TCP | `0.0.0.0/0` | API HTTPS |
| 443 | UDP | `0.0.0.0/0` | HTTP/3 (opcional) |

- [ ] Egress liberado para `0.0.0.0/0` (ACME, Mercado Pago, Brevo, GHCR).
- [ ] **Não** abrir 5432, 8080, 8081 ou 2019 para a internet.

## 2. Instância

- [ ] Criar instância **Ampere A1 (ARM64)** no Always Free
      (até 4 OCPU / 24 GB; 2 OCPU / 12 GB já atendem o piloto).
- [ ] Imagem **Ubuntu 24.04 LTS** (ou Oracle Linux 9).
- [ ] Adicionar a chave SSH pública na criação.
- [ ] Boot volume ≥ 50 GB (imagens Docker, logs e backups locais).
- [ ] Anotar o IP público e o hostname.
- [ ] (Opcional) Reservar IP público para não mudar após reboot.

## 3. DNS

- [ ] Criar registro `A` `api.fasttique.com.br` → IP público da VM.
- [ ] Aguardar propagação: `dig +short api.fasttique.com.br`.
- [ ] Confirmar que o IP resolve **antes** de subir o Caddy (ACME depende disso).

## 4. Primeiro acesso e hardening do SO

```bash
ssh -i ~/.ssh/fasttique_oci ubuntu@<IP>
```

- [ ] Atualizar o sistema:

```bash
sudo apt update && sudo apt upgrade -y
sudo apt install -y ca-certificates curl gnupg ufw fail2ban
```

- [ ] Criar usuário de deploy (ou usar `ubuntu`):

```bash
sudo adduser --disabled-password --gecos "" fasttique
sudo usermod -aG sudo fasttique
sudo mkdir -p /home/fasttique/.ssh
sudo cp ~/.ssh/authorized_keys /home/fasttique/.ssh/authorized_keys
sudo chown -R fasttique:fasttique /home/fasttique/.ssh
sudo chmod 700 /home/fasttique/.ssh
sudo chmod 600 /home/fasttique/.ssh/authorized_keys
```

- [ ] SSH somente por chave (edite `/etc/ssh/sshd_config`):

```text
PasswordAuthentication no
PermitRootLogin no
PubkeyAuthentication yes
```

```bash
sudo systemctl restart ssh
```

- [ ] Firewall do SO (além do Security List/NSG da OCI):

```bash
sudo ufw default deny incoming
sudo ufw default allow outgoing
sudo ufw allow 22/tcp
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw allow 443/udp
sudo ufw enable
sudo ufw status verbose
```

> Em imagens OCI que usam `iptables`/`netfilter-persistent` em vez de UFW,
> libere as mesmas portas nas chains `INPUT` e persista com
> `sudo netfilter-persistent save`. Não deixe UFW e iptables conflitando.

- [ ] Ativar atualizações de segurança automáticas:

```bash
sudo apt install -y unattended-upgrades
sudo dpkg-reconfigure -plow unattended-upgrades
```

- [ ] (Opcional) `fail2ban` para SSH:

```bash
sudo systemctl enable --now fail2ban
```

## 5. Docker + Compose

```bash
sudo install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg \
  | sudo gpg --dearmor -o /etc/apt/keyrings/docker.gpg
sudo chmod a+r /etc/apt/keyrings/docker.gpg
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] \
https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" \
  | sudo tee /etc/apt/sources.list.d/docker.list >/dev/null
sudo apt update
sudo apt install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
```

- [ ] Permitir que o usuário de deploy use Docker:

```bash
sudo usermod -aG docker fasttique
# saia e entre novamente para o grupo valer
docker version
docker compose version
```

- [ ] Limitar logs do Docker para não encher o disco
      (`/etc/docker/daemon.json`):

```json
{
  "log-driver": "json-file",
  "log-opts": {
    "max-size": "20m",
    "max-file": "5"
  }
}
```

```bash
sudo systemctl restart docker
```

## 6. Código e configuração

```bash
sudo mkdir -p /opt/fasttique
sudo chown fasttique:fasttique /opt/fasttique
sudo -u fasttique git clone <repo-url> /opt/fasttique
cd /opt/fasttique
```

- [ ] Criar `infra/.env` **no host**, a partir de `infra/.env.example`.
- [ ] Proteger o arquivo:

```bash
chmod 600 infra/.env
```

- [ ] Preencher todos os campos de produção conforme
      [`docs/deploy-runbook.md`](deploy-runbook.md#2-infracenv-de-produção).
- [ ] Gerar segredos fortes:

```bash
openssl rand -base64 48   # JWT_SECRET
openssl rand -base64 32   # CRED_KEY
```

- [ ] Validar a configuração:

```bash
cd /opt/fasttique/infra
docker compose config --quiet
```

## 7. Acesso ao GHCR (imagem privada)

Se o pacote do GHCR for privado, autentique o host com um PAT com
`read:packages`:

```bash
echo "<PAT>" | docker login ghcr.io -u <usuario-github> --password-stdin
```

Alternativa: tornar o pacote público em **GitHub > Packages > Package settings**
e manter apenas o push autenticado pelo workflow.

## 8. Primeiro deploy

```bash
cd /opt/fasttique
BACKEND_IMAGE=ghcr.io/<owner>/fasttique-backend:<tag> \
  bash infra/scripts/deploy.sh
```

- [ ] `docker compose ps` mostra `postgres`, `backend` e `caddy` saudáveis.
- [ ] `curl -fsS https://api.fasttique.com.br/actuator/health`.
- [ ] `curl -fsSI https://api.fasttique.com.br/actuator/health` mostra
      `Strict-Transport-Security` e `X-Content-Type-Options: nosniff`.
- [ ] Caddy emitiu certificado válido (`docker compose logs caddy`).
- [ ] Security List/NSG e UFW permitem 80/443 e bloqueiam o resto.

## 9. Backups

- [ ] Testar o dump manual:

```bash
cd /opt/fasttique
BACKUP_DIR=/var/backups/fasttique bash infra/scripts/backup-db.sh
```

- [ ] Criar timer systemd (exemplo `/etc/systemd/system/fasttique-backup.service`):

```ini
[Unit]
Description=FastTique PostgreSQL backup
After=docker.service
Requires=docker.service

[Service]
Type=oneshot
User=fasttique
WorkingDirectory=/opt/fasttique
Environment=BACKUP_DIR=/var/backups/fasttique
Environment=BACKUP_KEEP=30
ExecStart=/usr/bin/bash infra/scripts/backup-db.sh
```

`/etc/systemd/system/fasttique-backup.timer`:

```ini
[Unit]
Description=Daily FastTique backup

[Timer]
OnCalendar=*-*-* 03:15:00
Persistent=true

[Install]
WantedBy=timers.target
```

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now fasttique-backup.timer
systemctl list-timers fasttique-backup.timer
```

- [ ] Criptografar antes de sair do host (exemplo com `age` ou `gpg`) e
      replicar para storage externo (OCI Object Storage, S3, outro host).
- [ ] Testar **restore** em um banco descartável periodicamente.
- [ ] Nunca usar `infra/scripts/dev-down.sh --wipe` em produção.

## 10. Monitoração e operação

- [ ] UptimeRobot (ou similar) em
      `https://api.fasttique.com.br/actuator/health`.
- [ ] `DISCORD_WEBHOOK` configurado para alertas de erro/pagamento.
- [ ] Alertas de disco (`df -h`) e memória; volume de logs limitado no Docker.
- [ ] Rotacionar `JWT_SECRET`/`CRED_KEY` apenas com plano de migração
      (CRED_KEY nova torna credenciais OAuth antigas ilegíveis).
- [ ] Guardar cópia offline dos secrets em cofre (1Password/Bitwarden/Vault).

## 11. GitHub Actions (deploy automatizado)

Em **Settings > Environments > production > Secrets**:

- [ ] `OCI_HOST`
- [ ] `OCI_USER`
- [ ] `OCI_SSH_KEY`
- [ ] `OCI_DEPLOY_PATH` (ex.: `/opt/fasttique`)

Depois:

- [ ] Rodar `backend-deploy` via `workflow_dispatch` e validar.
- [ ] Só então descomentar o trigger de `push` em
      `.github/workflows/backend-deploy.yml`.

## 12. Checklist final de go-live

- [ ] T012 (`docs/sandbox-checklist.md`) 100% verde com evidências.
- [ ] `mvn verify`, `npm run typecheck && npm run test && npm run build` e
      Playwright E2E verdes no commit publicado.
- [ ] `infra/.env` com `DEPLOYMENT_ENV=production` e `PAYMENT_MODE=mercadopago`.
- [ ] Netlify com `PUBLIC_API_URL=https://api.fasttique.com.br/api/v1`.
- [ ] CORS contém apenas o domínio real do frontend (HTTPS).
- [ ] Webhook e redirect URI do Mercado Pago iguais aos do `infra/.env`.
- [ ] Backup agendado, testado e replicado.
- [ ] `docs/runbook-evento.md` revisado e contatos de plantão preenchidos.
- [ ] Rollback ensaiado com uma tag anterior do GHCR.
