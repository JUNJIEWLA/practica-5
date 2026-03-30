(function () {
    const nameBox = document.getElementById("visitorNameBox");
    const chatBox = document.getElementById("visitorChatBox");
    const nameInput = document.getElementById("visitorName");
    const startBtn = document.getElementById("startChatBtn");
    const messagesEl = document.getElementById("visitorChatMessages");
    const msgInput = document.getElementById("visitorChatInput");
    const sendBtn = document.getElementById("visitorSendBtn");

    if (!nameBox || !chatBox || !nameInput || !startBtn || !messagesEl || !msgInput || !sendBtn) {
        return;
    }

    const storageKey = "blogChatConversationId";
    let socket = null;

    const esc = (value) => {
        const div = document.createElement("div");
        div.textContent = value ?? "";
        return div.innerHTML;
    };

    const appendMessage = (msg) => {
        const isMine = msg.senderType === "visitor";
        const alignClass = isMine ? "text-end" : "text-start";
        const bubbleClass = isMine ? "bg-primary text-white" : "bg-white border";

        const item = document.createElement("div");
        item.className = `mb-2 ${alignClass}`;
        item.innerHTML = `
            <div class="d-inline-block rounded px-2 py-1 ${bubbleClass}" style="max-width: 90%;">
                <small class="d-block fw-semibold">${esc(msg.senderName || "Chat")}</small>
                <span>${esc(msg.text || "")}</span>
                <small class="d-block opacity-75">${esc(msg.timestamp || "")}</small>
            </div>
        `;
        messagesEl.appendChild(item);
        messagesEl.scrollTop = messagesEl.scrollHeight;
    };

    const openSocket = (visitorName) => {
        const existingId = localStorage.getItem(storageKey);
        const conversationId = existingId || (crypto.randomUUID ? crypto.randomUUID() : String(Date.now()));
        localStorage.setItem(storageKey, conversationId);

        const protocol = window.location.protocol === "https:" ? "wss" : "ws";
        const wsUrl = `${protocol}://${window.location.host}/ws/chat?role=visitor&name=${encodeURIComponent(visitorName)}&conversationId=${encodeURIComponent(conversationId)}`;

        socket = new WebSocket(wsUrl);

        socket.onopen = () => {
            nameBox.classList.add("d-none");
            chatBox.classList.remove("d-none");
            startBtn.disabled = true;
        };

        socket.onmessage = (event) => {
            try {
                const data = JSON.parse(event.data);
                if (data.type === "visitor_connected") {
                    messagesEl.innerHTML = "";
                    (data.messages || []).forEach(appendMessage);
                    return;
                }
                if (data.type === "message" && data.message) {
                    appendMessage(data.message);
                }
            } catch (e) {
                // ignorar mensajes inválidos
            }
        };

        socket.onclose = () => {
            startBtn.disabled = false;
        };
    };

    const sendMessage = () => {
        const text = msgInput.value.trim();
        if (!text || !socket || socket.readyState !== WebSocket.OPEN) {
            return;
        }

        socket.send(JSON.stringify({ message: text }));
        msgInput.value = "";
    };

    startBtn.addEventListener("click", () => {
        const visitorName = nameInput.value.trim();
        if (!visitorName) {
            nameInput.focus();
            return;
        }

        openSocket(visitorName);
    });

    sendBtn.addEventListener("click", sendMessage);
    msgInput.addEventListener("keydown", (event) => {
        if (event.key === "Enter") {
            event.preventDefault();
            sendMessage();
        }
    });
})();
