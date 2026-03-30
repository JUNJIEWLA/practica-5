(function () {
    const listEl = document.getElementById("adminConversationList");
    const titleEl = document.getElementById("adminChatTitle");
    const statusEl = document.getElementById("adminChatStatus");
    const messagesEl = document.getElementById("adminChatMessages");
    const inputEl = document.getElementById("adminChatInput");
    const sendBtn = document.getElementById("adminSendBtn");

    if (!listEl || !titleEl || !statusEl || !messagesEl || !inputEl || !sendBtn) {
        return;
    }

    const protocol = window.location.protocol === "https:" ? "wss" : "ws";
    const socket = new WebSocket(`${protocol}://${window.location.host}/ws/chat?role=admin`);

    let selectedConversationId = null;
    let state = { conversations: [] };

    const esc = (value) => {
        const div = document.createElement("div");
        div.textContent = value ?? "";
        return div.innerHTML;
    };

    const renderMessages = () => {
        const conv = state.conversations.find((c) => c.id === selectedConversationId);
        messagesEl.innerHTML = "";

        if (!conv) {
            titleEl.textContent = "Selecciona un visitante";
            statusEl.textContent = "Sin conversación";
            statusEl.className = "badge bg-secondary";
            inputEl.disabled = true;
            sendBtn.disabled = true;
            return;
        }

        titleEl.textContent = `Conversación con ${conv.visitorName}`;
        statusEl.textContent = conv.isOnline ? "En línea" : "Desconectado";
        statusEl.className = `badge ${conv.isOnline ? "bg-success" : "bg-secondary"}`;
        inputEl.disabled = false;
        sendBtn.disabled = false;

        (conv.messages || []).forEach((msg) => {
            const isAdmin = msg.senderType === "admin";
            const alignClass = isAdmin ? "text-end" : "text-start";
            const bubbleClass = isAdmin ? "bg-primary text-white" : "bg-light border";

            const item = document.createElement("div");
            item.className = `mb-2 ${alignClass}`;
            item.innerHTML = `
                <div class="d-inline-block rounded px-2 py-1 ${bubbleClass}" style="max-width: 90%;">
                    <small class="d-block fw-semibold">${esc(msg.senderName || "Usuario")}</small>
                    <span>${esc(msg.text || "")}</span>
                    <small class="d-block opacity-75">${esc(msg.timestamp || "")}</small>
                </div>
            `;
            messagesEl.appendChild(item);
        });

        messagesEl.scrollTop = messagesEl.scrollHeight;
    };

    const renderList = () => {
        const conversations = state.conversations || [];
        if (conversations.length === 0) {
            listEl.innerHTML = "<div class=\"list-group-item text-muted\">No hay visitantes conectados.</div>";
            selectedConversationId = null;
            renderMessages();
            return;
        }

        listEl.innerHTML = conversations.map((conv) => {
            const active = conv.id === selectedConversationId ? "active" : "";
            const status = conv.isOnline ? "En línea" : "Desconectado";
            return `
                <button type="button" class="list-group-item list-group-item-action ${active}" data-id="${esc(conv.id)}">
                    <div class="fw-semibold">${esc(conv.visitorName)}</div>
                    <small>${status}</small>
                </button>
            `;
        }).join("");

        if (!selectedConversationId && conversations[0]) {
            selectedConversationId = conversations[0].id;
        }

        renderMessages();
    };

    listEl.addEventListener("click", (event) => {
        const button = event.target.closest("button[data-id]");
        if (!button) {
            return;
        }
        selectedConversationId = button.dataset.id;
        renderList();
    });

    const sendMessage = () => {
        const text = inputEl.value.trim();
        if (!text || !selectedConversationId || socket.readyState !== WebSocket.OPEN) {
            return;
        }

        socket.send(JSON.stringify({
            conversationId: selectedConversationId,
            message: text
        }));

        inputEl.value = "";
    };

    sendBtn.addEventListener("click", sendMessage);
    inputEl.addEventListener("keydown", (event) => {
        if (event.key === "Enter") {
            event.preventDefault();
            sendMessage();
        }
    });

    socket.onmessage = (event) => {
        try {
            const data = JSON.parse(event.data);
            if (data.type === "admin_state") {
                state.conversations = data.conversations || [];
                if (selectedConversationId && !state.conversations.some((c) => c.id === selectedConversationId)) {
                    selectedConversationId = null;
                }
                renderList();
            }
        } catch (e) {
            // ignorar mensajes inválidos
        }
    };
})();
