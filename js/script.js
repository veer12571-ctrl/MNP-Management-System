// ============================================
// MNP Management System - Frontend Logic
// Connects HTML forms to the Java backend
// ============================================

const REGISTER_URL = "http://localhost:8081/register";
const LOGIN_URL    = "http://localhost:8082/login";
const PORT_URL     = "http://localhost:8083/port-request";
const ADMIN_URL    = "http://localhost:8084";

/** Escape user-controlled text before injecting into innerHTML (XSS defense). */
function esc(value) {
    return String(value == null ? "" : value)
        .replace(/&/g, "&amp;")
        .replace(/</g, "&lt;")
        .replace(/>/g, "&gt;")
        .replace(/"/g, "&quot;")
        .replace(/'/g, "&#39;");
}

function statusBadge(status) {
    const safe = esc(status || "Pending");
    const cls = safe.toLowerCase();
    return '<span class="status ' + cls + '">' + safe + "</span>";
}

function formatDate(value) {
    if (!value) return "-";
    // Backend returns "2026-09-10 12:00:00" or ISO; keep date part
    return esc(String(value).substring(0, 10));
}

async function fetchJson(url, options) {
    const response = await fetch(url, options);
    let data = {};
    try {
        data = await response.json();
    } catch (e) {
        data = { error: "Invalid server response" };
    }
    if (!response.ok) {
        throw new Error(data.error || ("Request failed (" + response.status + ")"));
    }
    return data;
}

function userRowHtml(r, withCancel) {
    let html = "<tr>" +
        "<td>" + esc(r.requestId) + "</td>" +
        "<td>" + esc(r.mobile) + "</td>" +
        "<td>" + esc(r.currentNetwork) + "</td>" +
        "<td>" + esc(r.newNetwork) + "</td>" +
        "<td>" + statusBadge(r.status) + "</td>" +
        "<td>" + formatDate(r.submittedAt) + "</td>";
    if (withCancel) {
        html += "<td>";
        if (r.status === "Pending") {
            html += '<button class="btn btn-reject btn-small" data-cancel-id="' + esc(r.requestId) + '">Cancel</button>';
            html += ' <button class="btn btn-small" data-edit-id="' + esc(r.requestId) + '">Edit</button>';
        } else {
            html += "-";
        }
        html += "</td>";
    }
    return html + "</tr>";
}

// ---------- Register ----------
const registerForm = document.getElementById("register-form");
if (registerForm) {
    registerForm.addEventListener("submit", async function (event) {
        event.preventDefault();

        const fullName = document.getElementById("fullname").value.trim();
        const email    = document.getElementById("email").value.trim();
        const mobile   = document.getElementById("mobile").value.trim();
        const password = document.getElementById("password").value;
        const confirm  = document.getElementById("confirm-password").value;

        if (password !== confirm) {
            alert("Passwords do not match!");
            return;
        }
        if (password.length < 4) {
            alert("Password must be at least 4 characters.");
            return;
        }
        if (!/^[0-9]{10,15}$/.test(mobile)) {
            alert("Please enter a valid mobile number (10-15 digits).");
            return;
        }

        try {
            const result = await fetchJson(REGISTER_URL, {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ fullName, email, mobile, password })
            });
            alert(result.message || "Registration successful! Please login.");
            window.location.href = "login.html";
        } catch (err) {
            alert(err.message);
        }
    });
}

// ---------- Login ----------
const loginForm = document.getElementById("login-form");
if (loginForm) {
    loginForm.addEventListener("submit", async function (event) {
        event.preventDefault();

        const email    = document.getElementById("email").value.trim();
        const password = document.getElementById("password").value;

        try {
            const result = await fetchJson(LOGIN_URL, {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ email, password })
            });
            localStorage.setItem("userId", result.userId);
            localStorage.setItem("fullName", result.fullName);
            window.location.href = "dashboard.html";
        } catch (err) {
            alert(err.message);
        }
    });
}

// ---------- Port Request ----------
const portForm = document.getElementById("port-request-form");
if (portForm) {
    // Guard: must be logged in
    const userId = localStorage.getItem("userId");
    if (!userId) {
        alert("Please login first");
        window.location.href = "login.html";
    }

    portForm.addEventListener("submit", async function (event) {
        event.preventDefault();

        const uid = localStorage.getItem("userId");
        if (!uid) {
            alert("Please login first");
            window.location.href = "login.html";
            return;
        }

        const mobile         = document.getElementById("mobile").value.trim();
        const currentNetwork = document.getElementById("current-network").value;
        const newNetwork     = document.getElementById("new-network").value;
        const upc            = document.getElementById("upc").value.trim();
        const notes          = document.getElementById("notes").value.trim();

        if (!/^[0-9]{10,15}$/.test(mobile)) {
            alert("Please enter a valid mobile number (10-15 digits).");
            return;
        }

        // Prevent porting to the same network
        if (currentNetwork === newNetwork) {
            alert("Current network and new network must be different!");
            return;
        }
        if (!/^[A-Za-z0-9-]{4,30}$/.test(upc)) {
            alert("UPC code must be 4-30 letters/digits/dash.");
            return;
        }
        if (notes.length > 1000) {
            alert("Notes must be 1000 characters or less.");
            return;
        }

        try {
            const result = await fetchJson(PORT_URL, {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ userId: uid, mobile, currentNetwork, newNetwork, upc, notes })
            });
            alert("Request submitted! Your Request ID: " + result.requestId);
            window.location.href = "dashboard.html";
        } catch (err) {
            alert(err.message);
        }
    });
}

// ---------- Dashboard ----------
const greeting = document.getElementById("dashboard-name");
if (greeting) {
    const name = localStorage.getItem("fullName");
    greeting.textContent = name ? "Hello, " + name : "Hello";
}

const requestsBody = document.getElementById("requests-body");
if (requestsBody) {
    const userId = localStorage.getItem("userId");
    if (!userId) {
        window.location.href = "login.html";
    } else {
        fetchJson(PORT_URL + "?userId=" + encodeURIComponent(userId))
            .then(function (requests) {
                const count = document.getElementById("dashboard-count");
                if (!requests || requests.length === 0) {
                    requestsBody.innerHTML =
                        '<tr><td colspan="7" style="text-align:center;">No requests yet. <a href="port-request.html">Submit your first request</a>.</td></tr>';
                    if (count) count.textContent = "You have 0 requests.";
                    return;
                }
                if (count) count.textContent = "You have " + requests.length + " request(s).";
                requestsBody.innerHTML = requests.map(function (r) {
                    return userRowHtml(r, true);
                }).join("");
            })
            .catch(function () {
                requestsBody.innerHTML =
                    '<tr><td colspan="7" style="text-align:center;">Could not load requests. Is the backend running on port 8083?</td></tr>';
            });
    }
}

// ---------- Track Request ----------
const trackForm = document.getElementById("track-form");
if (trackForm) {
    trackForm.addEventListener("submit", async function (event) {
        event.preventDefault();
        const requestId = document.getElementById("request-id").value.trim();
        const box = document.getElementById("track-result");
        if (!requestId) return;

        box.classList.remove("hidden");
        box.classList.remove("error");
        box.innerHTML = "<p>Searching for " + esc(requestId) + "...</p>";

        try {
            const userId = localStorage.getItem("userId") || "";
            let url = PORT_URL + "?requestId=" + encodeURIComponent(requestId);
            if (userId) url += "&userId=" + encodeURIComponent(userId);
            const r = await fetchJson(url);
            box.innerHTML =
                "<h3>" + esc(r.requestId) + " " + statusBadge(r.status) + "</h3>" +
                "<p><strong>Mobile:</strong> " + esc(r.mobile) + "</p>" +
                "<p><strong>Route:</strong> " + esc(r.currentNetwork) + " &rarr; " + esc(r.newNetwork) + "</p>" +
                "<p><strong>UPC:</strong> " + esc(r.upc || r.upcCode || "-") + "</p>" +
                "<p><strong>Submitted:</strong> " + formatDate(r.submittedAt) + "</p>" +
                (r.notes ? "<p><strong>Notes:</strong> " + esc(r.notes) + "</p>" : "");
        } catch (err) {
            box.classList.add("error");
            box.innerHTML = "<p><strong>Not found:</strong> " + esc(err.message) + "</p>";
        }
    });
}

const trackTableBody = document.getElementById("track-table-body");
if (trackTableBody) {
    const userId = localStorage.getItem("userId");
    if (!userId) {
        trackTableBody.innerHTML =
            '<tr><td colspan="7" style="text-align:center;">Please <a href="login.html">login</a> to see your requests.</td></tr>';
    } else {
        fetchJson(PORT_URL + "?userId=" + encodeURIComponent(userId))
            .then(function (requests) {
                const count = document.getElementById("track-count");
                if (!requests || requests.length === 0) {
                    trackTableBody.innerHTML =
                        '<tr><td colspan="7" style="text-align:center;">No requests found.</td></tr>';
                    if (count) count.textContent = "";
                    return;
                }
                if (count) count.textContent = "Showing " + requests.length + " request(s).";
                trackTableBody.innerHTML = requests.map(function (r) {
                    return userRowHtml(r, true);
                }).join("");
            })
            .catch(function () {
                trackTableBody.innerHTML =
                    '<tr><td colspan="7" style="text-align:center;">Could not load requests. Is the backend running?</td></tr>';
            });
    }
}

// ---------- User: cancel own Pending request ----------
document.addEventListener("click", async function (event) {
    const btn = event.target.closest("[data-cancel-id]");
    if (!btn) return;
    const requestId = btn.getAttribute("data-cancel-id");
    const userId = localStorage.getItem("userId");
    if (!userId) {
        alert("Please login first");
        window.location.href = "login.html";
        return;
    }
    if (!confirm("Cancel request " + requestId + "? Only Pending requests can be cancelled.")) return;
    try {
        const url = PORT_URL + "?requestId=" + encodeURIComponent(requestId) +
            "&userId=" + encodeURIComponent(userId);
        await fetchJson(url, { method: "DELETE" });
        alert(requestId + " cancelled.");
        window.location.reload();
    } catch (err) {
        alert(err.message);
    }
});

// ---------- Logout (user): keep admin session intact ----------
const logoutLink = document.getElementById("logout-link");
if (logoutLink) {
    logoutLink.addEventListener("click", function () {
        localStorage.removeItem("userId");
        localStorage.removeItem("fullName");
    });
}

// ---------- Admin Login ----------
const adminLoginForm = document.getElementById("admin-login-form");
if (adminLoginForm) {
    adminLoginForm.addEventListener("submit", async function (event) {
        event.preventDefault();
        const username = document.getElementById("username").value.trim();
        const password = document.getElementById("password").value;

        try {
            const result = await fetchJson(ADMIN_URL + "/admin-login", {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ username, password })
            });
            localStorage.setItem("adminUser", result.fullName || username);
            localStorage.setItem("adminUsername", username);
            if (result.adminToken) localStorage.setItem("adminToken", result.adminToken);
            window.location.href = "admin-dashboard.html";
        } catch (err) {
            alert(err.message);
        }
    });
}

const adminName = document.getElementById("admin-name");
if (adminName) {
    const name = localStorage.getItem("adminUser");
    if (name) adminName.textContent = "Hello, " + name;
}

// ---------- Admin: load all requests ----------
let adminCache = [];

function adminHeaders() {
    const t = localStorage.getItem("adminToken") || "";
    const h = { "Content-Type": "application/json" };
    if (t) h["X-Admin-Token"] = t;
    return h;
}

function requireAdminLogin(err) {
    if (err && /401|Admin login required/i.test(err.message || "")) {
        alert("Admin session expired. Please login again.");
        localStorage.removeItem("adminToken");
        window.location.href = "admin-login.html";
        return true;
    }
    return false;
}

function renderAdminRows(tbody, rows, compact) {
    if (!rows || rows.length === 0) {
        tbody.innerHTML = '<tr><td colspan="9" style="text-align:center;">No requests found.</td></tr>';
        return;
    }
    tbody.innerHTML = rows.map(function (r) {
        const safeId = esc(r.requestId);
        const actions =
            '<div class="action-buttons">' +
            '<button class="btn btn-approve" data-action="Approved" data-id="' + safeId + '">Approve</button>' +
            '<button class="btn btn-reject" data-action="Rejected" data-id="' + safeId + '">Reject</button>' +
            '<button class="btn btn-complete" data-action="Completed" data-id="' + safeId + '">Complete</button>' +
            "</div>";
        if (compact) {
            return "<tr>" +
                "<td>" + safeId + "</td>" +
                "<td>" + esc(r.userName || r.fullName || r.userId) + "</td>" +
                "<td>" + esc(r.mobile) + "</td>" +
                "<td>" + esc(r.currentNetwork) + " &rarr; " + esc(r.newNetwork) + "</td>" +
                "<td>" + statusBadge(r.status) + "</td>" +
                "<td>" + formatDate(r.submittedAt) + "</td>" +
                "<td>" + actions + "</td>" +
                "</tr>";
        }
        return "<tr>" +
            "<td>" + safeId + "</td>" +
            "<td>" + esc(r.userName || r.fullName || r.userId) + "</td>" +
            "<td>" + esc(r.mobile) + "</td>" +
            "<td>" + esc(r.currentNetwork) + "</td>" +
            "<td>" + esc(r.newNetwork) + "</td>" +
            "<td>" + esc(r.upc || r.upcCode || "-") + "</td>" +
            "<td>" + statusBadge(r.status) + "</td>" +
            "<td>" + formatDate(r.submittedAt) + "</td>" +
            "<td>" + actions + "</td>" +
            "</tr>";
    }).join("");
}

async function updateRequestStatus(requestId, status) {
    await fetchJson(ADMIN_URL + "/admin-update", {
        method: "POST",
        headers: adminHeaders(),
        body: JSON.stringify({ requestId, status })
    });
}

document.addEventListener("click", async function (event) {
    const btn = event.target.closest("[data-action][data-id]");
    if (!btn) return;
    const requestId = btn.getAttribute("data-id");
    const status = btn.getAttribute("data-action");
    if (!confirm("Set " + requestId + " to " + status + "?")) return;
    try {
        await updateRequestStatus(requestId, status);
        alert(requestId + " updated to " + status);
        if (typeof loadAdminRequests === "function") loadAdminRequests();
        if (typeof loadAdminLatest === "function") loadAdminLatest();
    } catch (err) {
        if (requireAdminLogin(err)) return;
        alert(err.message);
    }
});

const adminLatestBody = document.getElementById("admin-latest-body");
async function loadAdminLatest() {
    if (!adminLatestBody) return;
    try {
        const requests = await fetchJson(ADMIN_URL + "/admin-requests?limit=200", {
            headers: adminHeaders()
        });
        adminCache = requests;
        const total = document.getElementById("stat-total");
        const pending = document.getElementById("stat-pending");
        const approved = document.getElementById("stat-approved");
        const rejected = document.getElementById("stat-rejected");
        const completed = document.getElementById("stat-completed");
        if (total) total.textContent = requests.length;
        if (pending) pending.textContent = requests.filter(function (r) { return r.status === "Pending"; }).length;
        if (approved) approved.textContent = requests.filter(function (r) { return r.status === "Approved"; }).length;
        if (rejected) rejected.textContent = requests.filter(function (r) { return r.status === "Rejected"; }).length;
        if (completed) completed.textContent = requests.filter(function (r) { return r.status === "Completed"; }).length;
        renderAdminRows(adminLatestBody, requests.slice(0, 5), true);
    } catch (err) {
        if (requireAdminLogin(err)) return;
        adminLatestBody.innerHTML =
            '<tr><td colspan="7" style="text-align:center;">Could not load requests. Is AdminServlet running on port 8084?</td></tr>';
    }
}
if (adminLatestBody) loadAdminLatest();

const adminRequestsBody = document.getElementById("admin-requests-body");
const statusFilter = document.getElementById("status-filter");
const adminSearch = document.getElementById("admin-search");
async function loadAdminRequests() {
    if (!adminRequestsBody) return;
    try {
        const q = adminSearch && adminSearch.value.trim()
            ? "&search=" + encodeURIComponent(adminSearch.value.trim()) : "";
        const requests = await fetchJson(ADMIN_URL + "/admin-requests?limit=200" + q, {
            headers: adminHeaders()
        });
        adminCache = requests;
        applyAdminFilter();
    } catch (err) {
        if (requireAdminLogin(err)) return;
        adminRequestsBody.innerHTML =
            '<tr><td colspan="9" style="text-align:center;">Could not load requests. Is AdminServlet running on port 8084?</td></tr>';
    }
}
function applyAdminFilter() {
    if (!adminRequestsBody) return;
    const f = statusFilter ? statusFilter.value : "All";
    const rows = f === "All" ? adminCache : adminCache.filter(function (r) { return r.status === f; });
    renderAdminRows(adminRequestsBody, rows, false);
}
if (adminRequestsBody) {
    loadAdminRequests();
    if (statusFilter) statusFilter.addEventListener("change", applyAdminFilter);
    if (adminSearch) adminSearch.addEventListener("input", function () {
        clearTimeout(window.__adminSearchT);
        window.__adminSearchT = setTimeout(loadAdminRequests, 400);
    });
    const refreshBtn = document.getElementById("refresh-btn");
    if (refreshBtn) refreshBtn.addEventListener("click", loadAdminRequests);
}

document.querySelectorAll("#admin-logout-link").forEach(function (link) {
    link.addEventListener("click", function () {
        localStorage.removeItem("adminUser");
        localStorage.removeItem("adminUsername");
        localStorage.removeItem("adminToken");
    });
});

// ---------- User: edit own Pending request (notes / new network) ----------
document.addEventListener("click", async function (event) {
    const btn = event.target.closest("[data-edit-id]");
    if (!btn) return;
    const requestId = btn.getAttribute("data-edit-id");
    const userId = localStorage.getItem("userId");
    if (!userId) {
        alert("Please login first");
        window.location.href = "login.html";
        return;
    }
    const newNetwork = prompt("New network for " + requestId + " (leave blank to keep)?", "");
    if (newNetwork === null) return;
    const notes = prompt("Notes for " + requestId + " (leave blank to clear)?", "");
    if (notes === null) return;
    if (!newNetwork.trim() && !notes.trim()) {
        alert("Nothing to update.");
        return;
    }
    try {
        const url = PORT_URL + "?requestId=" + encodeURIComponent(requestId) +
            "&userId=" + encodeURIComponent(userId);
        await fetchJson(url, {
            method: "PUT",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ newNetwork: newNetwork.trim(), notes: notes.trim() })
        });
        alert(requestId + " updated.");
        window.location.reload();
    } catch (err) {
        alert(err.message);
    }
});
