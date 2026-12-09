const shortenForm = document.querySelector("#shorten-form");
const createButton = document.querySelector("#create-button");
const createMessage = document.querySelector("#create-message");
const linkResult = document.querySelector("#link-result");
const statsForm = document.querySelector("#stats-form");
const statsButton = document.querySelector("#stats-button");
const statsMessage = document.querySelector("#stats-message");
const statsResult = document.querySelector("#stats-result");
const statsCodeInput = document.querySelector("#stats-code");
let createdCode = "";

async function requestJson(url, options) {
    const response = await fetch(url, options);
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
        const message = data.detail || data.message || data.error || `Request failed (${response.status})`;
        throw new Error(message);
    }
    return data;
}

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
const templateForm = document.querySelector("#template-form");
const templateFileInput = document.querySelector("#template-file");
const runTemplateButton = document.querySelector("#run-template-button");
const agentMessage = document.querySelector("#agent-message");
const agentRunCard = document.querySelector("#agent-run-card");
const checkpointArea = document.querySelector("#checkpoint-area");
const checkpointActions = document.querySelector("#checkpoint-actions");
let currentRunId = "";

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

function renderTaskGraph(tasks) {
    const taskList = document.querySelector("#task-list");
    taskList.replaceChildren();
    for (const task of tasks || []) {
        const status = String(task.status || "PENDING").toLowerCase().replace(/_/g, "-");
        const item = textElement("li", "", `task-item task-${status}`);
        item.append(
            textElement("span", task.id, "task-id"),
            textElement("span", task.lastMessage || task.stage, "task-message"),
            textElement("span", status, "task-state")
        );
        taskList.append(item);
    }
}

function renderArtifacts(artifacts) {
    const artifactList = document.querySelector("#artifact-list");
    artifactList.replaceChildren();
    for (const artifact of artifacts || []) {
        artifactList.append(textElement("li", artifact));
    }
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
        showMessage(agentMessage, `Checkpoint ${checkpoint} submitted.`, false);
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
    renderCheckpoint(run);
}

templateForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    clearMessage(agentMessage);
    agentRunCard.hidden = true;

    const file = templateFileInput.files && templateFileInput.files[0];
    if (!file) {
        showMessage(agentMessage, "Choose a DOCX, PDF, or TXT template to upload.", true);
        return;
    }

    runTemplateButton.disabled = true;
    runTemplateButton.querySelector("span").textContent = "Uploading and running...";
    try {
        const data = await requestJson("/api/v1/orchestrator/runs/from-template", {
            method: "POST",
            body: new FormData(templateForm)
        });
        renderAgentRun(data);
        showMessage(agentMessage, `Template uploaded. Run ${data.runId} is ready for review.`, false);
    } catch (error) {
        showMessage(agentMessage, error.message, true);
    } finally {
        runTemplateButton.disabled = false;
        runTemplateButton.querySelector("span").textContent = "Upload and run";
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
        showMessage(agentMessage, "Run status refreshed.", false);
    } catch (error) {
        showMessage(agentMessage, error.message, true);
    } finally {
        button.disabled = false;
    }
});
