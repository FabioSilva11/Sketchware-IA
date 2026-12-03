const slides = {
  visual: {
    file: "include-editor.jpg", width: 540, height: 1200,
    alt: "Editor visual exibindo layouts incluídos",
    caption: "O editor mostra o conteúdo de layouts incluídos e permite reutilizar a mesma interface em várias instâncias."
  },
  studio: {
    caption: "A estrutura de um projeto Android Studio reúne código Java ou Kotlin, recursos XML e arquivos Gradle."
  },
  jogos: {
    file: "02_inspector_physics.png", width: 1220, height: 2712,
    alt: "Cena e inspetor de física da Game Engine 2D",
    caption: "Edite objetos no palco da Game Engine 2D e ajuste propriedades como física e colisões."
  }
};

const buttons = document.querySelectorAll("[data-slide]");
const image = document.getElementById("gallery-image");
const device = document.getElementById("gallery-device");
const code = document.getElementById("gallery-code");
const caption = document.getElementById("gallery-caption");
const original = document.getElementById("gallery-original");

function selectSlide(name) {
  const slide = slides[name];
  const active = [...buttons].find((button) => button.dataset.slide === name);
  if (!slide || !active || active.getAttribute("aria-pressed") === "true") return;
  for (const control of buttons) {
    control.setAttribute("aria-pressed", String(control === active));
  }
  const hasImage = Boolean(slide.file);
  device.hidden = !hasImage;
  code.hidden = hasImage;
  original.hidden = !hasImage;
  caption.textContent = slide.caption;
  if (hasImage) {
    image.src = "./media/" + slide.file;
    image.alt = slide.alt;
    image.width = slide.width;
    image.height = slide.height;
    original.href = image.src;
  }
  const preview = hasImage ? device : code;
  preview.classList.remove("gallery-image-in");
  requestAnimationFrame(() => requestAnimationFrame(() => preview.classList.add("gallery-image-in")));
}

for (const button of buttons) {
  button.addEventListener("click", () => selectSlide(button.dataset.slide));
}

for (const link of document.querySelectorAll("[data-open-slide]")) {
  link.addEventListener("click", () => selectSlide(link.dataset.openSlide));
}

if ("IntersectionObserver" in window && !matchMedia("(prefers-reduced-motion: reduce)").matches) {
  const observer = new IntersectionObserver((entries) => {
    for (const entry of entries) {
      if (!entry.isIntersecting) continue;
      entry.target.classList.add("reveal-in");
      observer.unobserve(entry.target);
    }
  }, { threshold: 0.15 });

  document.querySelectorAll("[data-reveal]").forEach((element) => observer.observe(element));
}
