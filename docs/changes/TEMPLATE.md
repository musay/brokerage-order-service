# CP-NNNN: <short title>

<!--
A change proposal (CP) describes one behavior change before it is coded. See constitution.md, "Specs".
1. Copy this file to docs/changes/NNNN-short-name.md, using the next free number.
2. Keep it to about one page, and delete these guidance comments.
3. Get it reviewed before writing code.
Status moves Proposed -> Accepted -> Implemented, or ends as Rejected or Superseded by CP-NNNN.
-->

Status: Proposed

Date: YYYY-MM-DD

Author: <name>

## Why
<!-- The problem or request, who needs it and a link to the ticket. -->

## Spec changes
<!--
The delta to docs/spec.md. New ids take the next free number. Ids are never reused or renumbered.
Leave out any heading that has nothing under it.
-->

**Added**
- **BR-n.** <the rule, worded as it will appear in the spec> -> `ERROR_CODE`, if it introduces one

**Modified**
- **BR-n.** Before: <current wording>. After: <new wording>.

**Removed**
- **BR-n.** <the rule>. Reason: <why it no longer applies>.

**Acceptance criteria**

| ID | Given | When | Then |
|---|---|---|---|
| AC-n | | | |

## Contract and data impact
<!--
Endpoints, request and response fields, statuses, error codes, Flyway migrations.
Say whether existing clients keep working. Write "None" if nothing changes.
-->

## Out of scope
<!-- 
What a reader might expect this change to cover, but it does not.
-->

## Decisions
<!-- 
Link the new or updated ADR for any choice a reasonable engineer could make differently.
-->

## Done when
- [ ] The spec changes above are applied to `docs/spec.md` in the same PR as the code
- [ ] Tests cite the new and changed ids in `@DisplayName`
- [ ] ADRs are added or updated for the decisions above
- [ ] `./mvnw verify` is green
- [ ] Status is set to `Implemented`
