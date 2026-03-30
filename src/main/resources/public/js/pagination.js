(function () {
    const nav = document.getElementById("paginationNav");
    const container = document.getElementById("articlesContainer");
    const pagination = document.getElementById("paginationContainer");

    if (!nav || !container || !pagination) {
        return;
    }

    const filterActive = (nav.dataset.filter || "").trim().length > 0;
    if (filterActive) {
        return;
    }

    const esc = (value) => {
        const div = document.createElement("div");
        div.textContent = value ?? "";
        return div.innerHTML;
    };

    const buildCard = (articulo) => {
        const tags = (articulo.etiquetas || []).map((tag) =>
            `<a href="/etiquetas/${encodeURIComponent(tag)}" class="badge bg-secondary me-1 text-decoration-none">${esc(tag)}</a>`
        ).join("");

        return `
            <div class="card mb-3">
                <div class="card-body">
                    <h2 class="card-title">${esc(articulo.titulo)}</h2>
                    <h6 class="card-subtitle mb-2 text-muted">
                        Autor: ${esc(articulo.autor)} | Fecha: ${esc(articulo.fecha)}
                    </h6>
                    <p class="card-text">${esc(articulo.resumen)}</p>
                    <a href="/articulo/${articulo.id}" class="btn btn-primary btn-sm">Leer más &rarr;</a>
                    <div class="mt-2">${tags}</div>
                </div>
            </div>
        `;
    };

    const buildPagination = (current, total) => {
        if (total <= 1) {
            return "";
        }

        const pages = [];
        const min = Math.max(1, current - 2);
        const max = Math.min(total, current + 2);

        pages.push(`
            <li class="page-item ${current === 1 ? "disabled" : ""}">
                <a class="page-link" href="/?pagina=1" data-page="1">&laquo;&laquo;</a>
            </li>
        `);

        pages.push(`
            <li class="page-item ${current === 1 ? "disabled" : ""}">
                <a class="page-link" href="/?pagina=${current - 1}" data-page="${current - 1}">Anterior</a>
            </li>
        `);

        for (let i = min; i <= max; i += 1) {
            pages.push(`
                <li class="page-item ${i === current ? "active" : ""}">
                    <a class="page-link" href="/?pagina=${i}" data-page="${i}">${i}</a>
                </li>
            `);
        }

        pages.push(`
            <li class="page-item ${current === total ? "disabled" : ""}">
                <a class="page-link" href="/?pagina=${current + 1}" data-page="${current + 1}">Siguiente</a>
            </li>
        `);

        pages.push(`
            <li class="page-item ${current === total ? "disabled" : ""}">
                <a class="page-link" href="/?pagina=${total}" data-page="${total}">&raquo;&raquo;</a>
            </li>
        `);

        return pages.join("");
    };

    const updateFromApi = async (page) => {
        const response = await fetch(`/api/articulos?pagina=${page}`, {
            headers: {
                "X-Requested-With": "fetch"
            }
        });

        if (!response.ok) {
            return;
        }

        const data = await response.json();
        const cards = (data.articulos || []).map(buildCard).join("");

        container.innerHTML = cards || "<div class=\"alert alert-info\">No hay artículos publicados todavía. ¡Sé el primero en escribir uno!</div>";
        pagination.innerHTML = buildPagination(data.paginaActual, data.totalPaginas);

        nav.dataset.current = String(data.paginaActual);
        nav.dataset.total = String(data.totalPaginas);

        const nextUrl = new URL(window.location.href);
        nextUrl.searchParams.set("pagina", String(data.paginaActual));
        window.history.pushState({ pagina: data.paginaActual }, "", nextUrl);
    };

    pagination.addEventListener("click", async (event) => {
        const link = event.target.closest("a[data-page]");
        if (!link) {
            return;
        }

        const item = link.closest("li");
        if (item && item.classList.contains("disabled")) {
            event.preventDefault();
            return;
        }

        event.preventDefault();
        const page = Number(link.dataset.page);
        if (!Number.isFinite(page) || page < 1) {
            return;
        }

        await updateFromApi(page);
    });

    window.addEventListener("popstate", async (event) => {
        const page = event.state?.pagina || Number(new URL(window.location.href).searchParams.get("pagina")) || 1;
        await updateFromApi(page);
    });
})();
