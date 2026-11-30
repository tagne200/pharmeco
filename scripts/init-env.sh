#!/usr/bin/env sh
# Crée un fichier .env local avec des secrets aléatoires. Ne remplace jamais un .env existant.
set -eu
cd "$(dirname "$0")/.."
if [ -f .env ]; then
  echo ".env existe déjà : rien n'est modifié."
  exit 0
fi
rand() { openssl rand -base64 "$1" | tr -d '\n'; }
alnum() { openssl rand -base64 48 | tr -dc 'A-Za-z0-9' | cut -c1-"$1"; }
DEMO_PASSWORD="$(alnum 16)"
cat > .env <<EOF
POSTGRES_PASSWORD=$(alnum 32)
MEDIFLUX_JWT_SECRET=$(rand 48)
MEDIFLUX_DEMO_ENABLED=true
MEDIFLUX_DEMO_PASSWORD=$DEMO_PASSWORD
EOF
chmod 600 .env
echo ".env créé. Mot de passe des comptes de démonstration : $DEMO_PASSWORD"
