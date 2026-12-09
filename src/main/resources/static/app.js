const shortenForm = document.querySelector("#shorten-form");
const createButton = document.querySelector("#create-button");
const createMessage = document.querySelector("#create-message");
const linkResult = document.querySelector("#link-result");
const statsForm = document.querySelector("#stats-form");
const statsButton = document.querySelector("#stats-button");
const statsMessage = document.querySelector("#stats-message");
const statsResult = document.querySelector("#stats-result");
const statsCodeInput = document.querySelector("#stats-code");
const authForm = document.querySelector("#auth-form");
const authStatus = document.querySelector("#auth-status");
const authUsernameInput = document.querySelector("#auth-username");
const authPasswordInput = document.querySelector("#auth-password");
const signOutButton = document.querySelector("#sign-out-button");
let basicAuthorization = "";
let authenticatedUsername = "";
let createdCode = "";

async function requestJson(url, options) {
    const requestOptions = { ...options, headers: new Headers(options && options.headers ? options.headers : {}) };
    if (basicAuthorization) {
        requestOptions.headers.set("Authorization", basicAuthorization);
    }
    const response = await fetch(url, requestOptions);
    const text = await response.text();
    let data = {};
    if (text) {
        try {
            data = JSON.parse(text);
        } catch {
            data = { message: text };
        }
    }
    if (!response.ok) {
        if (response.status === 401) {
            basicAuthorization = "";
            authenticatedUsername = "";
            updateAuthStatus();
        }
        const message = data.detail || data.message || data.error || `Request failed (${response.status})`;
        throw new Error(message);
    }
    return data;
}

function updateAuthStatus() {
    const signedIn = Boolean(basicAuthorization);
    authStatus.textContent = signedIn ? `Signed in: ${authenticatedUsername}` : "Sign in";
    authForm.querySelector('button[type="submit"]').hidden = signedIn;
    signOutButton.hidden = !signedIn;
    authUsernameInput.disabled = signedIn;
    authPasswordInput.disabled = signedIn;
    if (signedIn) {
        authPasswordInput.value = "";
    }
}

authForm.addEventListener("submit", (event) => {
    event.preventDefault();
    authenticatedUsername = authUsernameInput.value.trim();
    basicAuthorization = `Basic ${btoa(`${authenticatedUsername}:${authPasswordInput.value}`)}`;
    updateAuthStatus();
    authForm.closest("details").open = false;
});

signOutButton.addEventListener("click", () => {
    basicAuthorization = "";
    authenticatedUsername = "";
    authUsernameInput.disabled = false;
    authPasswordInput.disabled = false;
    authPasswordInput.value = "";
    authUsernameInput.value = "";
    updateAuthStatus();
});

function showMessage(element, message, isError) {
    element.textContent = message;
    element.classList.toggle("error", isError);
    element.hidden = false;
}

function clearMessage(element) {
    element.textContent = "";
    element.classList.remove("error");
    element.hidden = true;
}

function formatDate(value) {
    if (!value) {
        return "Never";
    }
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? "Unknown" : date.toLocaleString();
}

function renderStats(data) {
    document.querySelector("#stats-result-code").textContent = data.code;
    document.querySelector("#stats-click-count").textContent = data.clickCount;
    document.querySelector("#stats-destination").textContent = data.longUrl;
    document.querySelector("#stats-created").textContent = formatDate(data.createdAt);
    document.querySelector("#stats-expires").textContent = formatDate(data.expiresAt);
    document.querySelector("#stats-last-click").textContent = formatDate(data.lastAccessedAt);
    const statsShortUrl = document.querySelector("#stats-short-url");
    statsShortUrl.href = data.shortUrl;
    statsResult.hidden = false;
}

async function loadStats(code) {
    const normalizedCode = code.trim();
    if (!normalizedCode) {
        throw new Error("Enter a short code to look up.");
    }
    const data = await requestJson(`/api/v1/links/${encodeURIComponent(normalizedCode)}/stats`);
    renderStats(data);
    return data;
}

shortenForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    clearMessage(createMessage);
    linkResult.hidden = true;
    createButton.disabled = true;
    createButton.querySelector("span").textContent = "Creating...";

    const body = {
        longUrl: document.querySelector("#long-url").value.trim()
    };
    const customAlias = document.querySelector("#custom-alias").value.trim();
    const ttlHoursValue = document.querySelector("#ttl-hours").value;
    if (customAlias) {
        body.customAlias = customAlias;
    }
    if (ttlHoursValue) {
        body.ttlSeconds = Math.round(Number(ttlHoursValue) * 3600);
    }

    try {
        const data = await requestJson("/api/v1/links", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(body)
        });
        createdCode = data.code;
        document.querySelector("#result-code").textContent = data.code;
        const shortUrl = document.querySelector("#short-url");
        shortUrl.href = data.shortUrl;
        shortUrl.textContent = data.shortUrl;
        document.querySelector("#open-link").href = data.shortUrl;
        statsCodeInput.value = data.code;
        linkResult.hidden = false;
        document.querySelector("#created-stats").hidden = false;
        showMessage(createMessage, "Short link created. Share it or open it to record a click.", false);
        await refreshCreatedStats();
    } catch (error) {
        showMessage(createMessage, error.message, true);
    } finally {
        createButton.disabled = false;
        createButton.querySelector("span").textContent = "Create short link";
    }
});

async function refreshCreatedStats() {
    if (!createdCode) {
        return;
    }
    try {
        const data = await loadStats(createdCode);
        document.querySelector("#click-count").textContent = data.clickCount;
        document.querySelector("#expiry-summary").textContent = data.expiresAt
            ? `Expires ${formatDate(data.expiresAt)}`
            : "No expiry";
    } catch (error) {
        showMessage(createMessage, `Link created, but stats could not be loaded: ${error.message}`, true);
    }
}

document.querySelector("#copy-button").addEventListener("click", async () => {
    const shortUrl = document.querySelector("#short-url").href;
    try {
        await navigator.clipboard.writeText(shortUrl);
        showMessage(createMessage, "Short link copied to clipboard.", false);
    } catch (error) {
        showMessage(createMessage, `Could not copy the link: ${error.message}`, true);
    }
});

document.querySelector("#refresh-created-stats").addEventListener("click", refreshCreatedStats);

statsForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    clearMessage(statsMessage);
    statsButton.disabled = true;
    statsButton.textContent = "Looking up...";
    try {
        await loadStats(statsCodeInput.value);
        showMessage(statsMessage, "Stats updated.", false);
    } catch (error) {
        statsResult.hidden = true;
        showMessage(statsMessage, error.message, true);
    } finally {
        statsButton.disabled = false;
        statsButton.textContent = "Look up";
    }
});

const linksView = document.querySelector("#links-view");
const agentView = document.querySelector("#agent-view");
const linksModeButton = document.querySelector("#links-mode");
const agentModeButton = document.querySelector("#agent-mode");
const chatForm = document.querySelector("#agent-chat-form");
const chatInput = document.querySelector("#chat-message");
const chatTranscript = document.querySelector("#chat-transcript");
const chatSendButton = document.querySelector("#chat-send-button");
const templateFileInput = document.querySelector("#template-file");
const selectedFileLabel = document.querySelector("#selected-file");
const agentMessage = document.querySelector("#agent-message");
const agentRunCard = document.querySelector("#agent-run-card");
const checkpointArea = document.querySelector("#checkpoint-area");
const checkpointActions = document.querySelector("#checkpoint-actions");
let currentRunId = "";
let currentRun = null;
let previewContract = null;
let lastShortCode = "";
let lastShortUrl = "";
let clarificationAnswers = {};

appendChatMessage("assistant", "Hello! I can review a requirement document before running it, create a short link, or look up stats for a link I created. I work deterministically; ask a follow-up or give a clear instruction.");

function setMode(mode) {
    const showAgent = mode === "agent";
    linksView.hidden = showAgent;
    agentView.hidden = !showAgent;
    linksModeButton.classList.toggle("is-active", !showAgent);
    agentModeButton.classList.toggle("is-active", showAgent);
    linksModeButton.setAttribute("aria-selected", String(!showAgent));
    agentModeButton.setAttribute("aria-selected", String(showAgent));
}

linksModeButton.addEventListener("click", () => setMode("links"));
agentModeButton.addEventListener("click", () => setMode("agent"));

function textElement(tagName, text, className) {
    const element = document.createElement(tagName);
    element.textContent = text || "";
    if (className) {
        element.className = className;
    }
    return element;
}

function appendChatMessage(role, text, link) {
    const message = textElement("article", "", `chat-message chat-${role}`);
    message.setAttribute("aria-label", role === "user" ? "You" : "Agent");
    message.append(textElement("p", text, "chat-message-text"));
    if (link) {
        const anchor = textElement("a", link.label || link.href, "chat-link");
        anchor.href = link.href;
        anchor.target = "_blank";
        anchor.rel = "noopener noreferrer";
        message.append(anchor);
    }
    chatTranscript.append(message);
    chatTranscript.scrollTop = chatTranscript.scrollHeight;
}

function svgElement(name, attributes) {
    const element = document.createElementNS("http://www.w3.org/2000/svg", name);
    Object.entries(attributes).forEach(([key, value]) => element.setAttribute(key, value));
    return element;
}

function renderTaskGraph(tasks) {
    const graph = document.querySelector("#dag-graph");
    graph.replaceChildren();
    const nodes = tasks || [];
    if (!nodes.length) {
        graph.setAttribute("viewBox", "0 0 1 1");
        return;
    }

    const levels = new Map();
    for (const task of nodes) {
        const dependencies = (task.dependsOn || []).map((id) => levels.get(id)).filter(Number.isInteger);
        levels.set(task.id, dependencies.length ? Math.max(...dependencies) + 1 : 0);
    }

    const columns = new Map();
    const positions = new Map();
    const nodeWidth = 176;
    const nodeHeight = 76;
    const gapX = 62;
    const gapY = 28;
    const maxLevel = Math.max(...levels.values());
    for (const task of nodes) {
        const level = levels.get(task.id);
        const row = columns.get(level) || 0;
        columns.set(level, row + 1);
        positions.set(task.id, {
            x: level * (nodeWidth + gapX),
            y: row * (nodeHeight + gapY) + 12
        });
    }
    const maxRows = Math.max(...columns.values());
    const width = (maxLevel + 1) * nodeWidth + maxLevel * gapX;
    const height = maxRows * nodeHeight + Math.max(0, maxRows - 1) * gapY + 24;
    graph.setAttribute("viewBox", `0 0 ${width} ${height}`);
    graph.setAttribute("width", String(width));
    graph.setAttribute("height", String(height));
    graph.setAttribute("aria-label", `Workflow graph with ${nodes.length} tasks and their dependencies`);
    graph.append(svgElement("defs", {}));
    const defs = graph.querySelector("defs");
    const marker = svgElement("marker", {
        id: "dag-arrow", viewBox: "0 0 10 10", refX: "9", refY: "5",
        markerWidth: "7", markerHeight: "7", orient: "auto-start-reverse"
    });
    marker.append(svgElement("path", { d: "M 0 0 L 10 5 L 0 10 z", class: "dag-arrowhead" }));
    defs.append(marker);

    for (const task of nodes) {
        const target = positions.get(task.id);
        for (const dependencyId of task.dependsOn || []) {
            const source = positions.get(dependencyId);
            if (!source) {
                continue;
            }
            const startX = source.x + nodeWidth;
            const startY = source.y + nodeHeight / 2;
            const endX = target.x;
            const endY = target.y + nodeHeight / 2;
            const bend = Math.max(24, (endX - startX) / 2);
            graph.append(svgElement("path", {
                d: `M ${startX} ${startY} C ${startX + bend} ${startY}, ${endX - bend} ${endY}, ${endX} ${endY}`,
                class: "dag-edge",
                "marker-end": "url(#dag-arrow)"
            }));
        }
    }

    for (const task of nodes) {
        const position = positions.get(task.id);
        const status = String(task.status || "PENDING").toLowerCase().replace(/_/g, "-");
        const group = svgElement("g", { class: `dag-node dag-${status}` });
        group.append(svgElement("rect", {
            x: position.x, y: position.y, width: nodeWidth, height: nodeHeight, rx: "11"
        }));
        const title = svgElement("title", {});
        title.textContent = `${task.id}: ${task.lastMessage || task.stage}`;
        group.append(title);
        const idText = svgElement("text", { x: position.x + 12, y: position.y + 22, class: "dag-node-id" });
        idText.textContent = task.id;
        const stageText = svgElement("text", { x: position.x + 12, y: position.y + 42, class: "dag-node-stage" });
        stageText.textContent = task.stage;
        const stateText = svgElement("text", { x: position.x + 12, y: position.y + 62, class: "dag-node-state" });
        stateText.textContent = status.replace(/-/g, " ");
        group.append(idText, stageText, stateText);
        graph.append(group);
    }
}

function renderArtifacts(artifacts) {
    const artifactList = document.querySelector("#artifact-list");
    artifactList.replaceChildren();
    for (const artifact of artifacts || []) {
        artifactList.append(textElement("li", artifact));
    }
}

function renderRunList(elementId, values, emptyMessage) {
    const list = document.querySelector(`#${elementId}`);
    list.replaceChildren();
    const entries = values && values.length ? values : [emptyMessage];
    for (const value of entries) {
        list.append(textElement("li", value));
    }
}

function renderEngineeringResults(run) {
    const clarifications = Object.entries(run.clarifications || {})
        .map(([id, answer]) => `${id}: ${answer}`);
    const validations = (run.validationResults || []).map((item) =>
        `${item.result}: ${item.check} - ${item.details}`
    );
    renderRunList("run-assumptions", run.assumptions, "No assumptions recorded.");
    renderRunList("run-clarifications", clarifications, "No clarifications recorded.");
    renderRunList("run-validations", validations, "Validation has not run yet.");
    renderRunList("run-risks", run.risks, "No risks recorded.");
    renderRunList("run-tradeoffs", run.tradeoffs, "No trade-offs recorded.");
    renderRunList("run-limitations", run.limitations, "No limitations recorded.");
    renderRunList("run-warnings", run.validationWarnings, "No validation warnings.");
}

async function submitCheckpoint(checkpoint, clarifications, button) {
    button.disabled = true;
    clearMessage(agentMessage);
    try {
        const data = await requestJson(
            `/api/v1/orchestrator/runs/${encodeURIComponent(currentRunId)}/hitl/approve`,
            {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ checkpoint, clarifications: clarifications || {} })
            }
        );
        renderAgentRun(data);
        appendChatMessage("assistant", `Checkpoint ${checkpoint.replace(/_/g, " ").toLowerCase()} submitted. The run is now ${String(data.status).replace(/_/g, " ").toLowerCase()}.`);
    } catch (error) {
        showMessage(agentMessage, error.message, true);
    } finally {
        button.disabled = false;
    }
}

function renderCheckpoint(run) {
    checkpointActions.replaceChildren();
    const pending = run.pendingHitlCheckpoint;
    checkpointArea.hidden = !pending;
    if (!pending) {
        return;
    }

    const checkpoint = String(pending.checkpoint || "");
    const isClarification = checkpoint === "AMBIGUITY_CLARIFICATION";
    document.querySelector("#checkpoint-title").textContent = isClarification
        ? "Clarification needed"
        : "Human approval needed";
    document.querySelector("#checkpoint-description").textContent = isClarification
        ? "Answer the open questions below to resume the run."
        : pending.message || `Review the run before approving ${checkpoint}.`;

    if (isClarification) {
        const form = document.createElement("form");
        form.className = "clarification-form";
        const ambiguities = pending.ambiguities || run.ambiguities || [];

        ambiguities.forEach((ambiguity, index) => {
            const field = textElement("div", "", "clarification-field");
            const inputId = `clarification-answer-${index}`;
            const label = textElement("label", `${ambiguity.id}: ${ambiguity.question}`);
            label.htmlFor = inputId;
            const answer = document.createElement("textarea");
            answer.id = inputId;
            answer.required = true;
            answer.dataset.ambiguityId = ambiguity.id;
            answer.value = run.clarifications && run.clarifications[ambiguity.id]
                ? run.clarifications[ambiguity.id]
                : ambiguity.defaultAssumption || "";
            answer.setAttribute("aria-label", `Answer ${ambiguity.id}`);
            field.append(label, answer);
            form.append(field);
        });

        const submitButton = textElement("button", "Submit clarifications", "button button-primary");
        submitButton.type = "submit";
        form.append(submitButton);
        form.addEventListener("submit", async (event) => {
            event.preventDefault();
            const clarifications = {};
            form.querySelectorAll("textarea[data-ambiguity-id]").forEach((answer) => {
                clarifications[answer.dataset.ambiguityId] = answer.value.trim();
            });
            await submitCheckpoint(checkpoint, clarifications, submitButton);
        });
        checkpointActions.append(form);
        return;
    }

    const approveButton = textElement("button", `Approve ${checkpoint.replace(/_/g, " ").toLowerCase()}`, "button button-primary");
    approveButton.type = "button";
    approveButton.addEventListener("click", () => submitCheckpoint(checkpoint, {}, approveButton));
    checkpointActions.append(approveButton);
}

function renderAgentRun(run) {
    currentRunId = run.runId;
    currentRun = run;
    agentRunCard.hidden = false;
    document.querySelector("#run-id").textContent = run.runId || "";

    const status = String(run.status || "UNKNOWN");
    const statusElement = document.querySelector("#run-status");
    statusElement.textContent = status.replace(/_/g, " ");
    statusElement.className = `run-status status-${status.toLowerCase().replace(/_/g, "-")}`;

    const contract = run.contract || {};
    document.querySelector("#run-scenario").textContent = contract.scenario || "Unknown";
    document.querySelector("#run-target").textContent = contract.targetService || "Unknown";
    document.querySelector("#run-workspace").textContent = contract.repoPath || "Unknown";
    document.querySelector("#run-requirement").textContent = contract.requirementSummary || "Not provided";
    document.querySelector("#run-recovery").textContent =
        `${run.retries || 0} / ${run.replanCount || 0} / ${run.rollbacks || 0}`;

    const notice = status === "PAUSED_FOR_CLARIFICATION"
        ? "The run is waiting for your clarification."
        : status === "PAUSED_FOR_HUMAN_APPROVAL"
            ? "The run is waiting for your approval."
            : status === "COMPLETED"
                ? "All workflow tasks completed."
                : status === "FAILED"
                    ? "The run failed. Review the task messages and gate history."
                    : "Run status updated.";
    document.querySelector("#run-notice").textContent = notice;
    renderTaskGraph(run.taskGraph);
    renderArtifacts(run.artifactsTouched);
    renderEngineeringResults(run);
    const downloadButton = document.querySelector("#download-project-button");
    downloadButton.hidden = status !== "COMPLETED" || !run.projectArchivePath;
    renderCheckpoint(run);
}

function showRunOutcome(run) {
    if (run.pendingHitlCheckpoint && run.pendingHitlCheckpoint.checkpoint === "AMBIGUITY_CLARIFICATION") {
        const first = (run.pendingHitlCheckpoint.ambiguities || [])[0];
        appendChatMessage("assistant", `Run ${run.runId} needs clarification before continuing.${first ? `\n${first.id}: ${first.question}` : ""}\nReply with an answer, or use the clarification fields below.`);
        return;
    }
    if (run.pendingHitlCheckpoint) {
        appendChatMessage("assistant", `Run ${run.runId} is waiting for human approval at ${run.pendingHitlCheckpoint.checkpoint}. Reply "approve" to continue or "reject" to safe-stop it.`);
        return;
    }
    const artifacts = (run.artifactsTouched || []).map((path) => `- ${path}`).join("\n");
    const summary = run.status === "COMPLETED"
        ? `Run ${run.runId} completed. The release summary is ready.${artifacts ? `\nGenerated artifacts:\n${artifacts}` : ""}`
        : run.status === "FAILED"
            ? `Run ${run.runId} failed. Review the workflow tasks and refresh for more detail.`
            : `Run ${run.runId} is ${String(run.status).replace(/_/g, " ").toLowerCase()}.`;
    appendChatMessage("assistant", summary);
}

async function validateTemplate(file) {
    if (!/\.(docx|pdf|txt)$/i.test(file.name)) {
        throw new Error("Unsupported file type. Attach a DOCX, PDF, or TXT file.");
    }
    if (file.size === 0) {
        throw new Error("The attached file is empty.");
    }
    if (file.size > 10 * 1024 * 1024) {
        throw new Error("The file is larger than the 10 MB limit.");
    }
    const body = new FormData();
    body.append("file", file);
    const result = await requestJson("/api/v1/orchestrator/runs/validate-template", {
        method: "POST",
        body
    });
    previewContract = result.contract;
    const contract = result.contract;
    const warnings = result.warnings && result.warnings.length
        ? `\nValidation warnings:\n${result.warnings.map((warning) => `- ${warning}`).join("\n")}`
        : "\nValidation passed with no missing-field warnings.";
    appendChatMessage(
        "assistant",
        `I reviewed "${file.name}". Parsed requirement:\nScenario: ${contract.scenario}\nTarget: ${contract.targetService}\nWorkspace: ${contract.repoPath}\nSummary: ${contract.requirementSummary}${warnings}\n\nSay "start" to launch this run, or attach a corrected document.`
    );
    templateFileInput.value = "";
    selectedFileLabel.textContent = "No file attached";
}

async function startReviewedRun() {
    if (!previewContract) {
        appendChatMessage("assistant", "Attach a requirement template first, and I will validate it before starting.");
        return;
    }
    const data = await requestJson("/api/v1/orchestrator/runs/from-contract", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(previewContract)
    });
    previewContract = null;
    clarificationAnswers = {};
    renderAgentRun(data);
    showRunOutcome(data);
}

function parseClarificationAnswers(text, ambiguities) {
    const explicit = [...text.matchAll(/([A-Z]+-\d+)\s*:\s*([^;\n]+)/gi)];
    for (const match of explicit) {
        clarificationAnswers[match[1].toUpperCase()] = match[2].trim();
    }
    if (explicit.length === 0) {
        const next = ambiguities.find((item) => !clarificationAnswers[item.id]);
        if (next) {
            clarificationAnswers[next.id] = text.trim();
        }
    }
}

async function answerRunCheckpoint(text) {
    const pending = currentRun && currentRun.pendingHitlCheckpoint;
    if (!pending) {
        return false;
    }
    const checkpoint = String(pending.checkpoint || "");
    if (checkpoint === "AMBIGUITY_CLARIFICATION") {
        const ambiguities = pending.ambiguities || currentRun.ambiguities || [];
        parseClarificationAnswers(text, ambiguities);
        const unanswered = ambiguities.filter((item) => !clarificationAnswers[item.id]);
        if (unanswered.length) {
            appendChatMessage("assistant", `Thanks. ${unanswered[0].id}: ${unanswered[0].question}`);
            return true;
        }
        await submitCheckpoint(checkpoint, clarificationAnswers, chatSendButton);
        clarificationAnswers = {};
        return true;
    }
    if (/\b(approve|approved|yes|continue|proceed|release|start)\b/i.test(text)) {
        await submitCheckpoint(checkpoint, {}, chatSendButton);
        return true;
    }
    if (/\b(reject|stop|cancel)\b/i.test(text)) {
        chatSendButton.disabled = true;
        try {
            const data = await requestJson(
                `/api/v1/orchestrator/runs/${encodeURIComponent(currentRunId)}/hitl/reject`,
                {
                    method: "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify({ checkpoint, reason: text })
                }
            );
            renderAgentRun(data);
            appendChatMessage("assistant", `The run was safe-stopped at ${checkpoint.replace(/_/g, " ").toLowerCase()}.`);
        } finally {
            chatSendButton.disabled = false;
        }
        return true;
    }
    appendChatMessage("assistant", `This run is waiting for ${checkpoint.replace(/_/g, " ").toLowerCase()}. Reply "approve" to continue or "reject" to safe-stop it.`);
    return true;
}

function extractUrl(text) {
    const match = text.match(/https?:\/\/[^\s<>"']+/i);
    return match ? match[0].replace(/[),.!?]+$/, "") : "";
}

async function handleLinkRequest(text) {
    const url = extractUrl(text);
    if (url && (/\b(shorten|short link|create|make|generate)\b/i.test(text) || text.trim() === url)) {
        const data = await requestJson("/api/v1/links", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ longUrl: url })
        });
        lastShortCode = data.code;
        lastShortUrl = data.shortUrl;
        appendChatMessage("assistant", `Done. Your shortened URL is ${data.shortUrl}. Ask me for its stats or use the link to open it.`, {
            href: data.shortUrl,
            label: data.shortUrl
        });
        return true;
    }
    if (lastShortUrl
        && (/\bshort(?:ened)? url\b|\bshort link\b/i.test(text)
            || /\b(show|repeat|open|where is|what is)\b.*\b(it|that|my link|short link|url)\b/i.test(text))
        && !/\b(stats|clicks|performance|how many)\b/i.test(text)) {
        appendChatMessage("assistant", `Your shortened URL is ${lastShortUrl}.`, {
            href: lastShortUrl,
            label: "Open short link"
        });
        return true;
    }
    if (/\b(stats|clicks|performance|how many)\b/i.test(text)) {
        const code = lastShortCode || (currentRun && currentRun.finalSummary && currentRun.finalSummary.shortCode);
        if (!code) {
            appendChatMessage("assistant", "I do not have a short link in this conversation yet. Ask me to shorten an http:// or https:// URL first.");
            return true;
        }
        const stats = await loadStats(code);
        appendChatMessage("assistant", `${stats.shortUrl} has ${stats.clickCount} click${stats.clickCount === 1 ? "" : "s"}. Destination: ${stats.longUrl}. Expires: ${formatDate(stats.expiresAt)}.`, {
            href: stats.shortUrl,
            label: "Open short link"
        });
        return true;
    }
    return false;
}

chatForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    clearMessage(agentMessage);
    const text = chatInput.value.trim();
    const file = templateFileInput.files && templateFileInput.files[0];
    if (!file && !text) {
        return;
    }

    appendChatMessage("user", file ? `${text ? `${text}\n` : ""}Review attached requirement: ${file.name}` : text);
    chatInput.value = "";
    chatSendButton.disabled = true;
    try {
        if (file) {
            await validateTemplate(file);
        } else if (currentRun && currentRun.pendingHitlCheckpoint) {
            await answerRunCheckpoint(text);
        } else if (previewContract && /\b(start|run|launch|proceed)\b/i.test(text)) {
            await startReviewedRun();
        } else if (await handleLinkRequest(text)) {
            return;
        } else if (/\b(status|progress|run|workflow|task|result)\b/i.test(text) && currentRun) {
            const taskSummary = (currentRun.taskGraph || [])
                .map((task) => `${task.id}: ${String(task.status).toLowerCase().replace(/_/g, " ")}`)
                .join("\n");
            appendChatMessage("assistant", `Run ${currentRun.runId} is ${String(currentRun.status).replace(/_/g, " ").toLowerCase()}.\n${taskSummary}`);
        } else if (previewContract) {
            appendChatMessage("assistant", `The template is ready to run for ${previewContract.targetService}. Say "start" to launch it, or attach another file to review.`);
        } else {
            appendChatMessage("assistant", "I can shorten a URL, check stats for a link created here, or validate a DOCX/PDF/TXT requirement template. What would you like to do?");
        }
    } catch (error) {
        showMessage(agentMessage, error.message, true);
        appendChatMessage("assistant", `I could not complete that request: ${error.message}`);
    } finally {
        chatSendButton.disabled = false;
    }
});

templateFileInput.addEventListener("change", () => {
    const file = templateFileInput.files && templateFileInput.files[0];
    selectedFileLabel.textContent = file ? file.name : "No file attached";
});

chatInput.addEventListener("keydown", (event) => {
    if (event.key === "Enter" && !event.shiftKey) {
        event.preventDefault();
        chatForm.requestSubmit();
    }
});

document.querySelector("#refresh-run-button").addEventListener("click", async (event) => {
    if (!currentRunId) {
        return;
    }
    const button = event.currentTarget;
    button.disabled = true;
    try {
        const data = await requestJson(`/api/v1/orchestrator/runs/${encodeURIComponent(currentRunId)}`);
        renderAgentRun(data);
        appendChatMessage("assistant", `Run ${data.runId} refreshed: ${String(data.status).replace(/_/g, " ").toLowerCase()}.`);
    } catch (error) {
        showMessage(agentMessage, error.message, true);
    } finally {
        button.disabled = false;
    }
});

document.querySelector("#download-project-button").addEventListener("click", async (event) => {
    if (!currentRunId || !basicAuthorization) {
        showMessage(agentMessage, "Sign in with a run viewer or operator account to download the project.", true);
        return;
    }
    const button = event.currentTarget;
    button.disabled = true;
    try {
        const response = await fetch(
            `/api/v1/orchestrator/runs/${encodeURIComponent(currentRunId)}/project`,
            { headers: { Authorization: basicAuthorization } }
        );
        if (!response.ok) {
            const details = await response.text();
            throw new Error(details || `Download failed (${response.status}).`);
        }
        const blobUrl = URL.createObjectURL(await response.blob());
        const link = document.createElement("a");
        link.href = blobUrl;
        link.download = `${currentRunId}.zip`;
        link.click();
        window.setTimeout(() => URL.revokeObjectURL(blobUrl), 1000);
    } catch (error) {
        showMessage(agentMessage, `Could not download the runnable project: ${error.message}`, true);
    } finally {
        button.disabled = false;
    }
});
