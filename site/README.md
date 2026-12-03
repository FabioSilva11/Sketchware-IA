# Site do Sketchware IA

A página é estática. O build compila o Tailwind CSS e reúne o HTML, JavaScript e as imagens em dist/.

~~~bash
npm ci
npm run build
~~~

Execute esses comandos na pasta site/. O GitHub Pages publica o diretório /docs da branch gh-pages, que recebe a saída do build.
