const engineSelect = document.getElementById('engineSelect');
const sampleSelect = document.getElementById('sampleSelect');
const queryInput = document.getElementById('queryInput');
const planInput = document.getElementById('planInput');
const uriInput = document.getElementById('uriInput');
const userInput = document.getElementById('userInput');
const passwordInput = document.getElementById('passwordInput');
const dbInput = document.getElementById('dbInput');
const collectionInput = document.getElementById('collectionInput');
const analyzeBtn = document.getElementById('analyzeBtn');
const paramBtn = document.getElementById('paramBtn');
const errorBanner = document.getElementById('errorBanner');
const resultsSection = document.getElementById('resultsSection');

let loadedSamples = [];

async function init() {
    try {
        const [healthRes, samplesRes] = await Promise.all([
            fetch('/api/health'),
            fetch('/api/samples')
        ]);
        const health = await healthRes.json();
        document.getElementById('demoPill').textContent = health.demoMode ? 'Demo Mode (Fixtures Ready)' : 'Live Mode';

        loadedSamples = await samplesRes.json();
        loadedSamples.forEach(s => {
            const opt = document.createElement('option');
            opt.value = s.id;
            opt.textContent = s.title;
            sampleSelect.appendChild(opt);
        });
        if (loadedSamples.length > 0) {
            sampleSelect.value = loadedSamples[0].id;
            applySample(loadedSamples[0]);
        }
    } catch (e) {
        showError('Failed to initialize profiler UI: ' + e.message);
    }
}

function applySample(sample) {
    engineSelect.value = sample.engine;
    queryInput.value = sample.query.trim();
    planInput.value = sample.planJson ? sample.planJson.trim() : '';
}

sampleSelect.addEventListener('change', () => {
    const found = loadedSamples.find(s => s.id === sampleSelect.value);
    if (found) applySample(found);
});

paramBtn.addEventListener('click', async () => {
    clearError();
    try {
        const res = await fetch('/api/parameterize', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ engine: engineSelect.value, query: queryInput.value })
        });
        const data = await res.json();
        if (!res.ok) throw new Error(data.error || 'Parameterization failed');
        renderReport({
            engine: data.engine,
            safetyPassed: true,
            safetyMessage: 'Read-only syntax check passed.',
            passedGate: true,
            parameterizedQuery: data,
            executionPlan: null,
            antiPatterns: [],
            recommendations: []
        });
    } catch (e) {
        showError(e.message);
    }
});

analyzeBtn.addEventListener('click', async () => {
    clearError();
    try {
        const payload = {
            engine: engineSelect.value,
            query: queryInput.value,
            planJson: planInput.value || null,
            uri: uriInput.value || null,
            user: userInput.value || null,
            password: passwordInput.value || null,
            database: dbInput.value || null,
            collection: collectionInput.value || null,
            applyIndex: false,
            confirmApply: false
        };
        const res = await fetch('/api/analyze', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(payload)
        });
        const data = await res.json();
        if (!res.ok) throw new Error(data.error || 'Analysis failed');
        renderReport(data);
    } catch (e) {
        showError(e.message);
    }
});

function renderReport(report) {
    resultsSection.classList.remove('hidden');

    const safetyBadge = document.getElementById('safetyBadge');
    safetyBadge.textContent = report.safetyPassed ? 'SAFETY: PASS' : 'SAFETY: BLOCKED';
    safetyBadge.className = 'badge ' + (report.safetyPassed ? 'badge-pass' : 'badge-fail');

    const gateBadge = document.getElementById('gateBadge');
    gateBadge.textContent = report.passedGate ? 'CI GATE: PASS' : 'CI GATE: FAIL';
    gateBadge.className = 'badge ' + (report.passedGate ? 'badge-pass' : 'badge-fail');

    document.getElementById('safetyMsg').textContent = report.safetyMessage || '';

    const pq = report.parameterizedQuery;
    document.getElementById('templateHash').textContent = pq ? pq.templateHash : '-';
    document.getElementById('positionalSql').textContent = pq ? pq.positionalTemplate : '-';
    document.getElementById('namedSql').textContent = pq ? pq.namedTemplate : '-';

    const bindingsBody = document.getElementById('bindingsBody');
    bindingsBody.innerHTML = '';
    if (pq && pq.bindings && pq.bindings.length > 0) {
        pq.bindings.forEach(b => {
            const tr = document.createElement('tr');
            tr.innerHTML = `<td>${b.index}</td><td>:${escapeHtml(b.name)}</td><td>${escapeHtml(b.type)}</td><td><code>${escapeHtml(b.originalValue)}</code></td>`;
            bindingsBody.appendChild(tr);
        });
    } else {
        bindingsBody.innerHTML = '<tr><td colspan="4" class="muted">No literal parameters extracted.</td></tr>';
    }

    const plan = report.executionPlan;
    const planEmpty = document.getElementById('planEmpty');
    const planContent = document.getElementById('planContent');
    if (plan) {
        planEmpty.classList.add('hidden');
        planContent.classList.remove('hidden');
        document.getElementById('kpiTime').textContent = plan.executionTimeMs.toFixed(2) + ' ms';
        document.getElementById('kpiExamined').textContent = plan.rowsExamined.toLocaleString();
        document.getElementById('kpiReturned').textContent = plan.rowsReturned.toLocaleString();
        document.getElementById('kpiRatio').textContent = plan.examinedToReturnedRatio.toFixed(2) + 'x';

        const scanBody = document.getElementById('scanNodesBody');
        scanBody.innerHTML = '';
        (plan.scanNodes || []).forEach(n => {
            const tr = document.createElement('tr');
            tr.innerHTML = `<td>${escapeHtml(n.nodeType)}</td><td>${escapeHtml(n.relationName || '-')}</td><td>${escapeHtml(n.indexName || '-')}</td><td>${n.rowsExamined.toLocaleString()}</td><td>${n.fullScan ? '<span class="badge badge-fail">YES</span>' : 'No'}</td>`;
            scanBody.appendChild(tr);
        });
    } else {
        planEmpty.classList.remove('hidden');
        planContent.classList.add('hidden');
    }

    const apList = document.getElementById('antiPatternsList');
    apList.innerHTML = '';
    if (!report.antiPatterns || report.antiPatterns.length === 0) {
        apList.innerHTML = '<div class="muted">No anti-patterns detected.</div>';
    } else {
        report.antiPatterns.forEach(ap => {
            const cls = ap.severity === 'HIGH' ? 'badge-fail' : 'badge-med';
            const card = document.createElement('div');
            card.className = 'finding-card';
            card.innerHTML = `
                <div class="finding-head">
                    <strong>${escapeHtml(ap.title)}</strong>
                    <span class="badge ${cls}">${escapeHtml(ap.severity)}</span>
                </div>
                <p>${escapeHtml(ap.description)}</p>
                <p class="muted"><strong>Evidence:</strong> ${escapeHtml(ap.evidence)}</p>
                <p><strong>Fix:</strong> ${escapeHtml(ap.recommendation)}</p>
            `;
            apList.appendChild(card);
        });
    }

    const recList = document.getElementById('recommendationsList');
    recList.innerHTML = '';
    if (!report.recommendations || report.recommendations.length === 0) {
        recList.innerHTML = '<div class="muted">No index changes recommended.</div>';
    } else {
        report.recommendations.forEach(rec => {
            const card = document.createElement('div');
            card.className = 'finding-card';
            const btn = document.createElement('button');
            btn.className = 'btn-copy';
            btn.textContent = 'Copy DDL';
            btn.addEventListener('click', () => navigator.clipboard.writeText(rec.ddlStatement));

            const head = document.createElement('div');
            head.className = 'finding-head';
            head.innerHTML = `<strong>${escapeHtml(rec.target)} (${escapeHtml(rec.engine)})</strong>`;
            head.appendChild(btn);

            const pre = document.createElement('pre');
            pre.className = 'code-box';
            pre.textContent = rec.ddlStatement;

            const why = document.createElement('p');
            why.className = 'muted';
            why.textContent = rec.rationale;

            card.appendChild(head);
            card.appendChild(pre);
            card.appendChild(why);
            recList.appendChild(card);
        });
    }
}

function showError(msg) {
    errorBanner.textContent = msg;
    errorBanner.classList.remove('hidden');
}

function clearError() {
    errorBanner.textContent = '';
    errorBanner.classList.add('hidden');
}

function escapeHtml(str) {
    return String(str ?? '')
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;');
}

init();
