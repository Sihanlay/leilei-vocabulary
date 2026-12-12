#!/bin/sh
set -eu

api_origin=${WORDBOOK_API_ORIGIN:-https://public-leilei-api.ryuryu.fun:8081}
mkdir -p web-dist
cp web/app.js web/style.css web-dist/
sed "s|name=\"wordbook-api\" content=\"\"|name=\"wordbook-api\" content=\"$api_origin\"|" web/index.html > web-dist/index.html
