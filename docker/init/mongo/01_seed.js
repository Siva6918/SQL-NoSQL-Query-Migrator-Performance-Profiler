db = db.getSiblingDB('queryprofiler');

const statuses = ['ACTIVE', 'SETTLED', 'PENDING'];
const tenants = ['acme-corp', 'globex', 'initech', 'umbrella', 'stark-ind'];
const batch = [];
const now = Date.now();

for (let i = 1; i <= 50000; i++) {
    batch.push({
        txId: 'tx_' + i,
        tenantId: tenants[i % tenants.length],
        status: statuses[i % statuses.length],
        amount: (i % 1000) + 15,
        createdAt: new Date(now - (i % 365) * 86400000)
    });
    if (batch.length === 5000) {
        db.transactions.insertMany(batch);
        batch.length = 0;
    }
}
if (batch.length > 0) {
    db.transactions.insertMany(batch);
}
