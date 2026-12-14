import type { SaveTransactionRequest } from '@/types'

export interface SubmissionIdentity {
  fingerprint: string
  key: string
}

/** Keep the same retry key until the user changes the submitted values. */
type IdentifiableSubmission = SaveTransactionRequest | {
  fromAccountId: number
  toAccountId: number
  amount: number | string
  transferDate?: string
  note?: string | null
  clientRequestId?: string
}

export function identifySubmission<Payload extends IdentifiableSubmission>(payload: Payload, identity: SubmissionIdentity): Payload & { clientRequestId: string } {
  const { clientRequestId: _ignored, ...values } = payload
  const fingerprint = JSON.stringify({ ...values, ...('type' in payload ? { tagIds: [...(payload.tagIds || [])].sort((left, right) => left - right) } : {}) })
  if (identity.fingerprint !== fingerprint || !identity.key) {
    identity.fingerprint = fingerprint
    identity.key = crypto.randomUUID()
  }
  return { ...payload, clientRequestId: identity.key }
}
