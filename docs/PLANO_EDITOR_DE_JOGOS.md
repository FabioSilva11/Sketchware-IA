# Plano de melhorias do editor de jogos do Sketchware IA

**12 de dezembro de 2026 · Implementação local e diagnóstico original**

O fluxo principal é arrastar um personagem, programá-lo com blocos e voltar ao canvas sem perder os encaixes. A primeira rodada de alterações protege esse percurso e mantém as Views nativas do Sketchware.

## O que mudou no código

| Área | Implementado nesta rodada | Limite atual |
|---|---|---|
| Salvamento e recuperação · 01–03, 05 | A fila em [GameProjectWriter](../app/src/main/java/pro/sketchware/activities/game/GameProjectWriter.java) recebe uma cópia serializada. Navegação e fechamento verificam a gravação. O repositório usa temporários exclusivos e recusa criar uma cena padrão sobre um documento ilegível. **Versão anterior** mostra um resumo antes de restaurar. | Há uma versão anterior do JSON, sem cópia dos recursos. A serialização e a confirmação ao sair ainda podem ocupar a interface. Não há exportação emergencial para outro destino. |
| Canvas e abas · 01, 07, 09 | As três páginas usam instâncias de `GamePageFragment`. A seleção e a câmera são recuperadas por cena. O histórico preserva os scripts de objetos que continuam presentes. A paleta usa um tipo próprio de arraste. O cancelamento de redimensionamento restaura a posição. | A atividade ainda coordena as Views. O histórico trabalha com cópias de estado e algumas alterações externas o invalidam. A adaptação completa para tablets segue pendente. |
| Objetos, cenas e blocos · 04, 08 | Duplicar copia os eventos locais e as pilhas soltas. A exclusão de uma cena com vínculos solicita substituto. O editor mostra nomes e grava destinos literais resolvidos por ID. Há validação de conexões, tratamento de literais iniciados por @, reassociação de eventos órfãos e proteção para prefabs em uso. | A conversão de destinos é gradual, ao editar eventos. Referências calculadas em execução exigem análise separada. A verificação estrutural ainda não cobre todos os tipos de argumento. |
| Configuração e arquivos · 06, 10–12 | **Configurações do jogo** permite escolher início, resolução, orientação, FPS e depuração. **Propriedades da cena** abre o inspetor. **Conferir arquivos e vínculos** usa [GameProjectReport](../app/src/main/java/pro/sketchware/activities/game/GameProjectReport.java) e permite localizar usos. Há comandos distintos para prévia da cena ou do jogo e para gerar com ou sem caixas de colisão. | Ainda faltam a matriz de colisões, o mapeamento ampliado de controles, a substituição de recursos em lote e a unificação dos motores. A equivalência entre prévia e APK não foi verificada. |
| Blocos 3D · 13 | [Game3DBlockTransfer](../app/src/main/java/pro/sketchware/activities/game3d/Game3DBlockTransfer.java) passa um identificador entre processos e guarda os dados em cache privado. O retorno confere cena, evento e versão. | Limite de 4 MiB por arquivo de intercâmbio. Os limites próprios do modelo, do grafo e dos rascunhos permanecem. |

**Verificação desta rodada.** Somente leitura e revisão estática dos fontes e dos recursos XML. Não foram criados nem executados testes, não houve compilação e o emulador não foi aberto. Os cenários abaixo registram critérios do plano original, sem resultados de execução.

## Diagnóstico anterior às alterações

A [revisão de referência no GitHub](https://github.com/FabioSilva11/Sketchware-IA/commit/179c527d0d11cf3b421add50f86eda631488019e) foi consultada antes das alterações. A pasta local não contém metadados Git. Na análise inicial, o hash de `GameEngineActivity.java` coincidia com o da branch principal. Os números de linha a seguir descrevem a cópia local original e mudaram após a implementação.

Esta é uma leitura estática. **Constatação** indica comportamento observável no código. **Risco** indica uma consequência a reproduzir em dispositivo. **Proposta** indica uma decisão de produto ou engenharia. Os roteiros são testes a executar. Não houve execução do Gradle, do emulador ou do APK nesta análise.

Atalhos para conferir as referências

- [Editor 2D](../app/src/main/java/pro/sketchware/activities/game/) reúne as duas atividades e as pastas `ui`, `blocks`, `model`, `runtime` e `compiler`.
- [Editor 3D](../app/src/main/java/pro/sketchware/activities/game3d/) contém a implementação nativa, conversores e rascunhos.
- [Editor clássico](../app/src/main/java/com/besome/sketch/design/DesignActivity.java) e [BlockPane](../app/src/main/java/com/besome/sketch/editor/logic/BlockPane.java) são as referências de interação.
- [Testes 2D existentes](../app/src/test/java/pro/sketchware/activities/game/GameProjectAndCatalogTest.java) e [auditoria anterior](../AUDITORIA_E_MELHORIAS_GAME_ENGINE_2D.md) dão contexto para as regressões.

### O que já funciona no desenho atual e vale preservar

| Etapa | Implementação atual | Decisão |
|---|---|---|
| Abrir projeto | `ProjectsAdapter.java` 138–141 distingue 3D de 2D. `ProjectsFragment.java` 106–114 abre a atividade correspondente | Manter o tipo do projeto ao duplicar, importar e restaurar. Testar também a entrada pela loja. |
| Navegar | `DesignActivity.java` 2074–2123 usa fragmentos de visualização, eventos, componentes e strings. `GameEngineActivity.java` 437–497 e 1318–1350 usa três páginas de Views com `PagerAdapter` | Manter as abas familiares. Criar fragmentos de jogo que hospedem as Views atuais e compartilhem a seleção. |
| Criar no canvas | `GamePaletteView.java` 241–327 aceita toque e arraste. `GameStageEditorView.java` 412–478 e 1568 em diante insere o objeto. A atividade suspende o gesto lateral sobre o palco | Conservar os dois modos de criar, o zoom, a grade, as camadas e o inspetor. |
| Programar | `GameLogicEditorActivity.java` 111–112, 320 e 370–381 reutiliza `logic_editor`, `ViewLogicEditor`, `BlockPane` e restaura pilhas soltas | Preservar o bloco de evento, as peças encaixáveis, a paleta por categoria e a área livre. Manter todo o percurso utilizável pelo toque. |
| Testar e gerar | `GameEngineActivity.java` 1135–1145 abre a cena atual. 1404–1467 salva, copia recursos e injeta o motor no projeto gerado | Tornar explícita a diferença entre testar uma cena e iniciar o jogo completo. |

**Revisão da auditoria anterior.** Já existem cópia de segurança e quarentena em `GameProjectRepository`, captura de `floatingStacks` em `GameLogicEditorActivity` 2263, propagação de renomeação em `GameProject` 213–290 e espera de receptores em `GameRuntimeView` 2567–2581. Os testes 2D já abordam renomeação, conversão, cópias e compilação de fonte gerada. Seria incorreto planejar tudo isso como se faltasse por completo. O trabalho agora é cobrir os casos que escapam desses mecanismos.

## 1. Correções prioritárias

P0 indica risco de perder trabalho. P1 afeta a lógica, a criação ou o resultado entregue. P2 melhora manutenção e conforto. Os números identificam itens do plano e seus testes.

### P0 · 01 — Desfazer no canvas pode reverter a lógica

**Constatação.** `GameStageEditorView.java` 83–95, 371–399 e 489–550 guarda objetos **e scripts** por cena. Ao restaurar, limpa e repõe os scripts. `GameEngineActivity.java` 959–979 recarrega o projeto após editar os blocos e reutiliza o palco. As pilhas anteriores sobrevivem na View.

**Como reproduzir o risco.** Mover o jogador de A para B. Abrir um evento dele, acrescentar um bloco e deixar uma pilha solta. Voltar à mesma cena e desfazer o movimento. Conferir o evento imediatamente e depois de reabrir o projeto. O estado capturado em A é anterior à nova lógica.

**Correção.** Primeiro invalidar o histórico incompatível ao trocar a revisão do documento por uma edição externa, avisando quando isso afetar Desfazer. Em seguida, registrar operações por ID. Mover guarda posição inicial e final. Redimensionar guarda dimensões. Excluir guarda o objeto, a ordem e as relações removidas. Somente uma operação que alterou scripts pode restaurá-los. Uma nova edição deve invalidar o refazer incompatível.

**Aceite definitivo.** Desfazer leva a A, refazer leva a B e ambos preservam a lógica recém-criada. Desfazer uma exclusão também recupera os eventos do objeto. Repetir após alternar cenas e editar pelo inspetor.

### P0 · 02 — Confirmação de salvamento sem verificar o disco

**Constatação.** `GameProjectRepository.java` 128–149 devolve um booleano em `saveToFile`, descartado por `save`. `GameLogicEditorActivity.java` 2534–2551 pode definir `RESULT_OK` com base em alterações pendentes. O retorno à atividade principal relê o disco mesmo sem avaliar o resultado em `GameEngineActivity.java` 167–169, 967. A abertura de lógica e de prévia também prossegue depois de chamar `save` em 945 e 1139.

**Impacto.** Se a criação do temporário falhar, a interface pode voltar à versão antiga. O usuário pode interpretar isso como erro de encaixe ou de execução.

**Correção.** Propagar resultado com revisão, destino e motivo da falha. Manter a edição em memória e o indicador “Alterações pendentes” até confirmar a gravação. Oferecer “Tentar novamente” e “Salvar uma cópia”. Consumir o resultado da atividade e recarregar somente uma revisão confirmada. Aguardar essa revisão antes de iniciar outro editor, testar ou compilar. O mesmo cuidado vale para o aviso de sucesso de `saveSketchwareRegistriesAsync` 1164–1171, pois `persistSketchwareManagers` 1189–1209 suprime exceções.

**Aceite.** Simular falha de escrita com um repositório de teste. A tela conserva blocos, posição e seleção, não mostra sucesso e permite repetir a operação. Após liberar a escrita, fechar e reabrir recupera exatamente a última revisão.

### P0 · 03 — Recuperação invisível e cópia boa em risco

**Constatação.** `GameProjectRepository.java` 63–126 cria `LoadResult` com aviso e origem da recuperação, mas `loadOrCreate` repassa apenas o projeto. A abertura em `GameEngineActivity.java` 747 não recebe o aviso. Em 383–442 do repositório há um temporário de nome fixo, cópia do arquivo anterior e caminhos alternativos que podem excluir ou regravar o destino diretamente.

**Cenário.** Deixar o JSON principal ilegível e o backup válido. Abrir o projeto. Em seguida testar ambos ilegíveis, arquivo vazio, diretório sem escrita e interrupção durante a substituição. Hoje o usuário pode receber uma versão anterior ou uma cena padrão sem explicação.

**Correção.** Separar projeto novo, documento recuperado e falha de leitura. Validar a estrutura antes de normalizar campos ausentes. Preservar originais e a última cópia validada até verificar a nova gravação. Exibir “Recuperamos uma cópia” com data, cenas e opções de abrir ou salvar separadamente. Se nenhuma versão for válida, suspender a gravação automática nesse destino até a escolha do usuário. Distinguir falha temporária de acesso de JSON inválido.

**Aceite.** Injetar erro a cada etapa de gravação. Sempre que havia uma versão íntegra, ao menos uma continua legível. Abertura em modo de recuperação não sobrescreve evidências. Projeto genuinamente novo abre normalmente.

### P1 · 04 — Apagar cena deixa conexões em blocos

**Constatação.** Ao excluir uma cena, `GameHierarchyDialog.java` 204–222 chama `GameProject.cleanupDeletedSceneReferences` 122–140. A rotina trata o início e objetos de cenas e prefabs. Não percorre scripts como a renomeação faz em 236–290. O seletor em `GameLogicEditorActivity.java` 1595–1603 oferece nomes. O catálogo em `GameBlockCatalog.java` 357–360 contém `loadScene` e `loadSceneWithTransition`.

**Cenário.** No menu, colocar “Ir para Fase 2” dentro de um “se”, repetir em um bloco solto e em um prefab. Apagar Fase 2. Os parâmetros podem continuar com o nome antigo. Criar outra cena com o mesmo nome pode até redirecionar a lógica para um destino diferente.

**Correção.** Usar um único percurso de referências para renomear, excluir, duplicar e validar. Incluir filhos, alternativas, argumentos encaixados, pilhas soltas e prefabs. Mostrar “3 usos em 2 eventos” com links e opções de substituir destino ou cancelar. Gravar IDs estáveis e exibir nomes. Preservar comandos especiais como `__next__`. Em projeto legado, resolver nomes apenas quando houver correspondência única. Não substituir textos livres.

**Aceite.** Nenhum bloco executável referencia silenciosamente uma cena ausente. Um rascunho desconectado preserva o texto e recebe aviso. Desfazer restaura destinos e cena inicial. Criar uma homônima não reconecta referências antigas.

### P1 · 05 — Gravação duplicada e concorrência com a compilação

**Constatação.** No toque da paleta, `GameEngineActivity.java` 446–453 chama a inserção e depois marca a alteração. A inserção já chama `onSceneModified` em `GameStageEditorView.java` 473–478, que marca a alteração em 807–811 da atividade. Cada marcação grava em 1035–1042. Há gravação também na pausa em 231–235 e durante o build em 1404–1409. A gravação inclui serialização, cópia e sincronização do arquivo.

**Risco.** Trabalho repetido na interface, backup com a mesma revisão do principal e duas gravações disputando o mesmo temporário caso os caminhos se sobreponham. O travamento e a disputa precisam de medição.

**Correção.** Uma única notificação por operação. Fila de escrita por projeto, com cópia imutável e número de revisão. Agrupar mudanças rápidas e confirmar o gesto ao soltar. A compilação deve usar a mesma revisão para JSON e recursos. Se houver edições posteriores, identificá-las como pendentes para o próximo build.

**Aceite.** Instrumentar a contagem de gravações. Um toque produz uma inserção e uma revisão. Arrastar por vários segundos produz um passo de histórico. Salvar, pausar e compilar em sequência não altera a revisão escolhida nem produz arquivo truncado.

### P1 · 06 — Separar depuração da versão distribuída

`GameHierarchyDialog.java` 659–673 grava `showDebugHitboxes` no projeto. A prévia usa a opção em `GameRuntimeView.java` 3905 e 4065. O código gerado lê a mesma chave em `GameApkSourceGenerator.java` 686 e desenha as caixas em 4026 e 4178. É possível levar uma visualização de diagnóstico para o jogo instalado.

**Proposta e aceite.** Diferenciar “Testar com depuração” de “Gerar para distribuição”. Na distribuição, desativar as caixas na cópia exportada e mostrar isso no resumo. Manter a preferência no editor. Com o mesmo projeto, verificar caixas visíveis na prévia de diagnóstico e ausentes no APK de distribuição. Permitir um APK de teste identificado.

## 2. Experiência de criação e fragmentos

### Fluxo de referência para guiar a interface

1. Criar jogo 2D, escolher uma cena vazia ou exemplo e confirmar orientação. Exibir a área visível da câmera sobre o mundo.
2. Arrastar um personagem para o palco e um botão para a camada de interface (HUD). Selecionar o personagem e tocar em **Eventos**. Manter o nome da cena e o alvo visíveis.
3. Adicionar o evento de botão, escolher o botão existente pelo seletor e abrir o bloco de início. Arrastar uma condição, encaixar uma verificação booleana e colocar a ação de pulo dentro dela.
4. Voltar ao mesmo enquadramento. Testar a cena. Se o botão não responder, abrir o diagnóstico do evento e retornar ao encaixe com problema.
5. Escolher **Testar desde o início** e depois gerar o APK. Reabrir o projeto e verificar que nenhuma pilha ou conexão mudou.

Esse é um roteiro de aceitação proposto. Os nomes exibidos devem ser traduzidos e validados contra o catálogo da versão.

### P1 · 07 — Organização das abas

| Área proposta | Responsabilidade e estado a preservar |
|---|---|
| Visualização · `GameDesignFragment` | Hospedar `GamePaletteView`, `GameStageEditorView` e inspetor. Guardar zoom, deslocamento, camada, grade, seleção e painel aberto por cena. |
| Eventos · `GameEventsFragment` | Hospedar `GameEventsView`. Filtrar por cena ou objeto, exibir parâmetro do evento e número de blocos conectados. Oferecer abrir, localizar alvo e duplicar. |
| Objetos · `GameObjectsFragment` | Hospedar `GameObjectsTabView`. Exibir hierarquia, ordem, visibilidade, bloqueio, prefabs e usos. Selecionar uma linha deve destacar o mesmo objeto no canvas. |
| Lógica · atividade existente | Manter a área ampla do `BlockPane`. Ao voltar, restaurar aba, alvo e posição anteriores. Associar cada rascunho a projeto, cena, objeto e evento. |

**Como migrar.** Primeiro extrair o estado compartilhado para um `ViewModel` da atividade. Salvar apenas identificadores e estado visual leve no `SavedStateHandle`. O documento durável fica no repositório. Um fragmento por vez recebe a View existente, observa o estado no ciclo de vida da sua View e libera callbacks em `onDestroyView`. A atividade continua responsável por barra, gaveta, navegação e compilação. Evitar manter uma View anexada a dois pais.

Hoje `onSaveInstanceState` em `GameEngineActivity.java` 240–249 cobre projeto, cena, paleta, inspetor e aba. A carga inicial em 776 vincula seleção nula. Adicionar restauração por ID com fallback se o alvo foi apagado. Testar rotação, retorno de gerenciador, recriação do processo e troca de projeto sem seleção vazando de um para outro.

### P1 · 08 — Contrato de arraste e conexão

| Gesto | Resposta visual e regra de dados | Teste |
|---|---|---|
| Arrastar da paleta | Sombra do objeto ou bloco, indicação do destino e rolagem nas bordas. Criar somente na soltura válida. | Cruzar a borda de uma aba e cancelar. Nada duplicado. |
| Inserir entre duas ações | Abrir espaço e realçar o encaixe. Ligar o fim da pilha inserida à continuação antiga. | Inserir B entre A e C. Após salvar, executar A, B, C uma vez. |
| Arrastar uma condição | Destacar apenas entradas compatíveis. Diferenciar valor, condição, comando e início de evento pela forma e por texto acessível. | Tentar inserir uma ação em condição. A ligação anterior permanece intacta. |
| Editar “se / senão” | Mostrar exatamente qual ramo vai receber a pilha. Preservar o outro ramo e a continuação. | Mover duas ações de um ramo para outro e desfazer. |
| Desencaixar ou substituir argumento | Deixar a peça anterior acessível como pilha solta. Nunca executar pilhas desconectadas. | Salvar, fechar, reabrir e reencaixar sem perder parâmetros nem posição. |
| Cancelar gesto | Restaurar o estado anterior e liberar o gesto do pager. Reservar dois dedos para zoom e deslocamento. | Interromper com segundo dedo, pausa e `ACTION_CANCEL`. Nenhuma exclusão acidental. |

**Implementação.** Reutilizar o encaixe do Sketchware. Validar as conexões antes de converter em `GameBlockBeanConverter`. Verificar IDs duplicados, ciclos, nós com dois pais, destinos ausentes, parâmetros obrigatórios e compatibilidade de tipos. Examinar sequência, dois ramos e argumentos. Tratar blocos antigos desconhecidos como dados preservados com aviso. Ao duplicar uma pilha, gerar novos IDs internos sem trocar o objeto de destino. Não alterar globalmente o comportamento dos projetos Android clássicos sem testes de regressão.

**Diagnóstico navegável.** Mostrar, por exemplo, “Fase 1 › Jogador › Ao tocar › Se › condição vazia”. Ao tocar, abrir o evento e centralizar o bloco. Distinguir erro que impede a execução, aviso de rascunho e simples sugestão. Permitir inserir por toque, escolher destino por lista e desfazer sem depender de gestos precisos.

### P1 · 09 — Canvas, câmera e inspetor

- Usar uma transformação comum para desenhar, selecionar e soltar objetos. Separar coordenadas do mundo das coordenadas do HUD. Testar zoom mínimo e máximo, câmera afastada da origem e objeto rotacionado. O objeto selecionado deve ser o que aparece na frente.
- Em `GameStageEditorView.java` 450–460, o limite do HUD é aplicado antes da grade. Se o arredondamento levar a posição para além do limite, reaplicar a restrição e avisar quando o controle for maior que a área útil. Testar dimensões que não sejam múltiplas da grade.
- A paleta usa 120 dp e o painel tem referência de 170 dp em `GameEngineActivity.java` 118 e 455. Em tela compacta, permitir recolher ambos e expandir o inspetor. Em tablet, manter propriedades ao lado. Verificar teclado aberto, fontes ampliadas e modo paisagem.
- Campos numéricos devem mostrar unidade, intervalo e erro no próprio campo. Confirmar uma única edição ao aplicar. Centralizar ações de bloquear, ocultar, duplicar e excluir entre hierarquia, palco e aba Objetos.

## 3. Configurações e arquivos

### P1 · 10 — Completar as configurações sem criar telas redundantes

O diálogo atual já oferece largura e altura virtuais, orientação, 30 ou 60 FPS e caixas de colisão em `GameHierarchyDialog.java` 550–673. O gerenciador de cenas já permite escolher o início. A gaveta da atividade em 360–433 já encaminha para imagens, sons, fontes, assets e outras ferramentas. A lista abaixo propõe integrar ou ampliar esses pontos.

| Entrada | Conteúdo proposto | Por que e como validar |
|---|---|---|
| Novo jogo e configurações gerais | Orientação, resolução virtual, proporção, política de escala e prévia de duas telas. Mostrar efeito de girar ou redimensionar antes de aplicar. | Evitar HUD cortado. Cancelar deve preservar a geometria original. Não redimensionar objetos silenciosamente. |
| Propriedades da cena | Tamanho do mundo, limites da câmera, fundo, gravidade, cena inicial e transição. Marcar o que é herdado do projeto. | Evitar confundir mundo com câmera. Mudar uma fase não pode alterar todas. |
| Física e colisão | Matriz de camadas, corpo, forma, gatilho e visualização do colisor do objeto selecionado. | Explicar por que dois objetos não colidem. Testar contato sólido e área de detecção. |
| Controles e HUD | Associação entre botão, evento e alvo, âncoras, áreas seguras e múltiplos toques. | Permitir caminhar e pular simultaneamente. Soltar ou pausar deve liberar todos os comandos. |
| Variáveis, mensagens e estado salvo | Escopo, tipo, valor inicial, usos, renomeação e limpeza de dados exclusivos do teste. | Diferenciar reiniciar fase de reiniciar partida. Mostrar os usos antes de remover uma variável. |
| Recursos e referências | Miniatura, formato, tamanho, origem, usos, arquivos ausentes e opção de religar. | Ao substituir um sprite, preservar os vínculos. Detectar nomes ambíguos antes do build. |
| Testar e distribuir | Cena atual ou inicial, revisão salva, diagnósticos, resumo de recursos, erros com link e opções de exportação compatíveis com o modo. | Evitar instalar um APK antigo achando que é a última compilação. Mostrar data e revisão do último sucesso. |
| Recuperação e histórico | Última gravação, cópias disponíveis, diferenças por cena e recuperação em cópia. | Restaurar um projeto danificado sem destruir os arquivos originais. |

Introduzir uma opção apenas quando o modelo, a leitura de projetos antigos, a prévia e o gerador a suportarem. Preferências do editor, como zoom e painel, ficam fora dos dados executáveis. Mover rótulos fixos como “Objects” e os títulos em `GameEngineActivity.java` 1051–1065 e 1318–1324 para recursos traduzíveis. Manter IDs e códigos dos blocos independentes do idioma.

### P1 · 11 — Portabilidade e migração

**Recursos.** `GameProjectRepository.java` 193–260 reúne nomes gerenciados e diretórios por tipo. A resolução também tenta `files/assets`. A compilação em `GameEngineActivity.java` 1448–1467 inclui os gerenciadores e a preparação do workspace. A diferença de caminhos exige um teste de ponta a ponta. Ela por si só não prova que um recurso falte no APK.

1. Montar um inventário por tipo e ID com nome exibido, caminho relativo, destino no pacote e locais de uso. Comparar o inventário com o conteúdo efetivamente gerado.
2. Testar imagens homônimas, nomes que se tornam iguais após normalização, fonte, som, recurso ausente e arquivo usado por prefab. Religar explicitamente um recurso ambíguo.
3. Versionar o documento. Ler uma cópia, migrar em memória, validar referências e comparar contagens de cenas, objetos, eventos, pilhas e argumentos. Manter o original até reabrir a cópia com sucesso. Versões futuras desconhecidas devem abrir em modo protegido.
4. Exportar o projeto editável pelo fluxo de `ExportProjectActivity.java` 152–155 e 180–218. Restaurar com outro `scId` sem acesso à pasta original. Comparar o inventário, testar a cena e compilar. Confirmar que uma edição no restaurado não muda a origem. Repetir para cada modo suportado.

## 4. Execução, 3D e testes

### P1 · 12 — Prévia e APK devem obedecer aos mesmos blocos

O editor 2D mantém a prévia em `GameRuntimeView` e emite uma segunda implementação em `GameApkSourceGenerator`. Por exemplo, ambos tratam o envio de mensagem com espera em 2567 e 2967, respectivamente. Encontrar os dois tratamentos não garante ordem ou tempo equivalentes.

**Plano.** Gerar uma matriz a partir de `GameBlockCatalog` com código, tipo, argumentos, conversão, suporte na prévia, suporte no APK e teste associado. Comparar a sequência de eventos com entradas e passo de tempo controlados. Começar pelas ações que mudam o fluxo. Extrair progressivamente avaliação de expressões, escalonamento e transições para código compartilhável pelo aplicativo gerado, sem depender de classes da interface do editor.

| Jogo mínimo | Resultado esperado em ambos |
|---|---|
| Botão altera contador e texto | Um toque gera uma mudança. Texto, número zero e literal iniciado por @ sobrevivem ao ciclo de edição. |
| Mensagem com dois receptores e espera | A ação seguinte do emissor ocorre após os dois receptores terminarem. Sem receptor, continua imediatamente. |
| Cena A → B → A | Início de cada cena ocorre uma vez por entrada. Variável global segue a regra da partida. Alvos da cena anterior são liberados. |
| Prefab com evento e duas instâncias | Cada instância reage com identidade própria. Remover uma não remove a lógica da outra. |
| Câmera móvel e botão fixo | O mundo se desloca. O botão e a área tocável coincidem durante todo o percurso. |
| Pausa, retorno e mudança de FPS | Sem toque preso, salto de tempo ou execução duplicada. Comparar deslocamento no mesmo tempo simulado. |

### P1 · 13 — Limite de abertura e rascunhos do 3D

O fluxo 3D já usa o `BlockPane` em `Game3DNativeBlocksActivity.java` 169, com recuperação e conflitos de rascunho em 211–229. `Game3DEditorActivity.java` 735–755 salva uma cópia da coleção antes de atualizar o estado. Esse padrão é útil para a recuperação 2D.

**Restrição confirmada.** Em `Game3DEditorActivity.java` 157–158 e 646–650, a abertura é recusada se o programa ultrapassa 180.000 unidades de comprimento da string ou o resumo de objetos ultrapassa 60.000. A mesma mensagem atribui os dois casos a muitos blocos. O retorno também verifica tamanho em `Game3DNativeBlocksActivity.java` 981–993. Uma cena com muitos objetos pode, portanto, impedir a abertura mesmo com pouca lógica.

**Correção.** Diferenciar as duas mensagens de imediato. Depois transportar por identificadores de projeto, cena, evento e revisão, carregando o conteúdo do repositório local. Preservar a detecção de conflito e limpar o rascunho apenas após gravação confirmada. Compartilhar gestos, diagnóstico e navegação com o 2D, mantendo os dados de transformação e execução de cada motor.

**Aceite.** Testar abaixo, no limite e acima de cada valor de forma independente. Verificar ida e volta, edição de evento grande, pilhas soltas, encerramento do processo e conflito de revisão. Um rascunho de outra cena jamais deve ser aplicado automaticamente.

## 5. Ordem de entrega e critérios de conclusão

| Etapa | Itens | Condição para avançar |
|---|---|---|
| 1. Proteger o trabalho | 01–03 e fila de 05 | Testes com erro de escrita, backup e edição cruzada passam. Desfazer uma transformação não apaga lógica. |
| 2. Proteger conexões | 04, 08 e migração de 11 | Projeto legado reabre com os mesmos vínculos. Operações destrutivas mostram os usos. Blocos soltos persistem sem executar. |
| 3. Restaurar o contexto visual | 07 e 09 | Fluxo completo por arraste e toque em celular e tablet. Alternar abas, girar e voltar da lógica preserva seleção e enquadramento. |
| 4. Conferir o jogo entregue | 06, 10–12 | Prévia e APK passam nos mesmos jogos mínimos. Projeto restaurado compila sem a pasta de origem. Cada configuração exposta tem efeito verificável. |
| 5. Ampliar projetos 3D | 13 | Eventos grandes abrem e retornam com integridade. Testes de rascunho e conflito continuam passando. |

**Primeira mudança recomendada.** Criar dois testes de regressão antes de alterar a interface. Um move o jogador, edita um evento e desfaz o movimento. O outro força a falha da gravação ao sair do editor de blocos. Registrar o comportamento inicial e repetir após a correção. São os testes que mais diretamente protegem o trabalho de quem monta um jogo arrastando peças.

**Onde testar.** Ampliar `GameProjectAndCatalogTest` para exclusão de cena e leitura de legado. Criar testes isolados para histórico, fila e falha de escrita. Usar testes instrumentados Android para gestos, ciclo de vida e troca de atividades. Manter os testes 3D existentes em [game3d](../app/src/test/java/pro/sketchware/activities/game3d/) e acrescentar os casos de tamanho. Para cada entrega, guardar projeto mínimo, passos, resultado previsto e observado, versão do Android, tamanho da tela e evidência da prévia e do APK. Compilar o Java gerado sozinho não confirma a interação no aparelho.
