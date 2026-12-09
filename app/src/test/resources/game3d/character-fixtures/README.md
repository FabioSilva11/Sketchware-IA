# Boneco Articulado: fixture de personagem 3D animado

Modelo original para os testes do Sketchware IA, gerado neste projeto a partir
de caixas, cores sólidas e curvas matemáticas. Não contém modelos, imagens ou
clipes de terceiros. O modelo, o gerador e seu teste são oferecidos sob
[CC0 1.0 Universal](LICENSE-CC0-1.0.txt). O próprio GLB tem os metadados de
origem/licença no campo `asset`.

O GLB 2 autocontido tem uma malha em quatro cores, uma pele de duas juntas
(`Base` e `Braco`) e dois clipes de 1 s: `Parado` mantém a pose e `Andar`
balança o braço coral entre −0,70 e +0,70 rad. O clipe `Andar` não muda a posição
raiz e não implementa movimento de jogo. Não há texturas externas, extensões,
câmeras ou arquivos adicionais.

## Regenerar e testar

Dentro desta pasta, com Python 3 e Godot 4 (testado com 4.7.2):

```sh
set -eu
fixture="$PWD"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
python3 generate_boneco.py --out "$tmp/boneco_articulado.glb"
cmp boneco_articulado.glb "$tmp/boneco_articulado.glb"
printf 'config_version=5\n' > "$tmp/project.godot"
mkdir -p "$tmp"/cache "$tmp"/config "$tmp"/data
XDG_CACHE_HOME="$tmp/cache" XDG_CONFIG_HOME="$tmp/config" XDG_DATA_HOME="$tmp/data" \
  godot --headless --path "$tmp" --script "$fixture/assert_stock_animation.gd" -- \
  "$fixture/boneco_articulado.glb"
```

O teste importa os bytes com o `GLTFDocument` sem alterações, verifica as cores,
o peso dos vértices nas duas juntas, os nomes dos clipes e a pose real aplicada
pelo `AnimationPlayer`. Em `Andar`, as poses aos 0,0 s e 0,5 s diferem 1,4 rad.
Em `Parado`, duas posições na linha do tempo mantêm a mesma pose.

Isso testa a fixture, **não** o importador do Sketchware nem o Android.
Para futura aceitação pela interface, usar o fluxo de Aparência quando estiver
disponível: escolher este GLB no Personagem, testar `Parado` e `Andar` na
prévia e comparar dois quadros do braço coral; confirmar separadamente que
o movimento e a colisão continuam pertencendo ao Personagem.

## Testar o protótipo do perfil separado

Este teste deve rodar a partir desta pasta. Ele importa pelo novo protótipo
Godot, em vez de só acionar a API do engine diretamente. Não é um teste do app.

```sh
set -eu
fixture="$PWD"
assets="$(cd ../../../../main/assets && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
ln -s "$assets/game3d" "$tmp/game3d"
printf 'config_version=5\n' > "$tmp/project.godot"
mkdir -p "$tmp"/cache "$tmp"/config "$tmp"/data
XDG_CACHE_HOME="$tmp/cache" XDG_CONFIG_HOME="$tmp/config" XDG_DATA_HOME="$tmp/data" \
  godot --headless --path "$tmp" --script "$fixture/assert_character_loader.gd" -- \
  "$fixture/boneco_articulado.glb"
```

O protótipo limita o arquivo a GLB 2 incorporado de até 2 MiB, uma malha
triangulada e uma pele (2 a 16 juntas), até 8 clipes de 12 s, cada um com
trilhas de rotação de juntas com interpolação `LINEAR` ou `STEP`. Não aceita
translação/escala animadas, morphs, arquivos externos ou extensões. A geração
da cena ocorre só após validar o hash, a topologia, os buffers, pesos,
matrizes e trilhas. Nada toca sem escolher um clipe.
