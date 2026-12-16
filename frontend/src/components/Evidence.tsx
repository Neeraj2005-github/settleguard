import type { Candidate, Result } from '../api/workflow'
import { categories } from '../api/workflow'
import { formatMoney, Table } from './Workflow'

function Candidates({ title, rows }: { title: string; rows: Candidate[] }) {
  return <div>
    <h3>{title} ({rows.length})</h3>
    {rows.length ? <Table label={title} headers={['Source row', 'Source record ID']}>
      {rows.map(({ id, rowNumber }) => <tr key={id}><td>{rowNumber}</td><td>{id}</td></tr>)}
    </Table> : <p className="muted">No eligible rows.</p>}
  </div>
}

export function Evidence({ result, ruleVersion }: { result: Result; ruleVersion: string }) {
  return <div className="evidence">
    <h3>{result.reference} · {categories[result.category]}</h3>
    <p>{result.explanation}</p>
    <dl className="metadata">
      <div><dt>Rule</dt><dd>{result.ruleCode} ({ruleVersion})</dd></div>
      <div><dt>Expected gross</dt><dd>{formatMoney(result.expectedAmount)}</dd></div>
      <div><dt>Provider gross</dt><dd>{formatMoney(result.actualAmount)}</dd></div>
      <div><dt>Difference</dt><dd>{formatMoney(result.amountDelta)}</dd></div>
      <div><dt>Expected status</dt><dd>{result.expectedStatus ?? '—'}</dd></div>
      <div><dt>Provider status</dt><dd>{result.actualStatus ?? '—'}</dd></div>
      <div><dt>Compared fields with differences</dt><dd>{result.mismatches.join(', ') || '—'}</dd></div>
    </dl>
    <div className="workflow-grid">
      <Candidates title="Internal candidates" rows={result.internalCandidates} />
      <Candidates title="Provider candidates" rows={result.providerCandidates} />
    </div>
  </div>
}
