# Joget Smart Search Plugin

Smart Farmer Search form element with progressive criteria builder, fuzzy matching, and confidence estimation.

## Features

- **Single Text Box Search**: Auto-detects patterns (ID/Phone → instant result)
- **Progressive Criteria Builder**: Build search criteria with confidence indicator
- **Fuzzy Matching**: Trigram similarity via `pg_trgm` (finds "Tabo" → "Thabo"), Levenshtein scoring, optional Soundex
- **REST API**: Full API for search operations
- **Application-Level Logic**: All search logic in Java, database for indexing only
- **Configurable Input Patterns**: Customize ID/phone detection regex per deployment
- **Auto-Select Single Result**: Automatically select when exactly one high-confidence match found
- **Configurable Value Storage**: Choose to store national ID, internal ID, or phone
- **Recent Farmers**: Quick-access to recently selected farmers (localStorage)
- **Offline Support**: Statistics caching, works offline with recent farmers
- **Connection Status**: Visual indicator for online/offline state

## Searching a record the properties name (8.2.0)

The same element searches any record, not only farmers, when its property `recordTable` names a
table or a view. Everything it does is set from its own properties, on its properties page under
*Search a Record*, and nothing of a domain is written into its code:

| Property | What it sets |
|---|---|
| `recordTable` | the table or view searched, e.g. `app_fd_person`; empty, with `recordQuery` empty too, means the farmer search, unchanged |
| `recordQuery` | (8.3.0) one `SELECT` statement searched instead of the table or view, read as `FROM (<statement>) r`; empty means `recordTable` is searched exactly as before. (8.3.1) It is the definition's text as it is written: a hash variable in it is refused, never filled |
| `exactColumn` | the column what is typed is looked for in exactly (a number), first |
| `fragmentColumn` | the column a fragment of what is typed is looked for in, case aside (a name), when the exact search finds nothing |
| `resultColumns` | the result's columns, in order, each with its heading: enough to tell two of the same name apart |
| `storeValue` | the column whose value the field stores; the exact column when empty |
| `populate` | `column:field` pairs: the form's fields a choice fills from the record chosen |
| `locks` | the form's fields that are locked: read-only to the keyboard, out of the tab order, closed to the pointer |
| `entityLabel` | the record in a word, used in "Choose the …" when a required choice is not made |
| `notFound` | the words shown when nothing is found; `{searched}` is replaced by what was typed; the officer stays on the search |

The page asks `RecordSearchWebService`
(`/jw/web/json/plugin/global.govstack.smartsearch.element.RecordSearchWebService/service`) with the
settings this server sealed when it drew the form (encrypted, and bound to a nonce the platform
issued), so no API definition, API identifier or key is needed, and a page cannot make the service
search a table or column of its own choosing. Table and column names must be plain names; what is
typed is only ever bound as a parameter, and a `%` or `_` typed is searched for as itself. A result
shows at most 20 rows and says when there are more.

`recordQuery` (8.3.0) lets a form search a view that an application realises in its readers and
never makes in the database: the statement stands where the view's name stood. It is the element's
own property, written by whoever builds the form and sealed with the rest, never built from what is
typed. It is refused, and the element says why, unless it begins with `SELECT` (a `WITH` is
refused) and holds, outside its quoted strings and names, no `;`, no comment (`--`, `/*`, `#`), no
`?`, no `$`, no backslash and no `)` it did not open, with every `(` and every quote closed and no
quoted string or name holding a backslash.

**The statement is the application definition's text, and nothing else (8.3.1).** Joget fills the
hash variables of an element's property (`#requestParam.x#`, `#form.table.column#`,
`#currentUser.x#`, any `#prefix.key#`) when the property is first read, with the value as it comes
and no escaping. A statement read that way would be built from a person's input: with
`... WHERE c_state = '#requestParam.state#'`, whoever opens the form's address would write the rest
of the statement. So:

- **Hash variables are refused, by name.** A `recordQuery` that holds a hash variable, inside a
  quoted string or name or outside, is refused and the element says which one and where (naming it
  without its hash signs, so that the words drawn on the form hold nothing to fill); so is any
  other `#` (inside quotes, where one could begin; outside, as the comment it is). No `#` stands in
  a statement the search runs.
- **The element never reads the filled text.** It keeps the statement as the platform hands it,
  before the platform's hash-variable map exists, and reads the statement from there, never through
  that map. Every other property is read as before, hash variables and all.
- **Only the statement the stored definition holds is sealed.** Before an element made from a
  definition seals a statement for its page, it reads the stored definition of the form it stands
  in (its own text, through no platform reader) and seals the statement only if it stands there,
  for this element, character for character. This refuses a statement the platform filled before
  the element was made (Joget fills a whole form's JSON first when it draws a form for a PDF) and
  one a page supplied (a form drawn from a text that was never saved). A form must therefore be
  **saved before its statement can be searched**: where an element is drawn outside a stored form,
  or with a statement the stored form does not hold (the form builder drawing an element alone, a
  preview of a form not yet saved), it shows the refusal in the search's place. Where the stored
  definition cannot be read, the statement is refused.
- **The service takes no statement from a request.** It reads settings only by opening the seal,
  and checks them again, so a statement with a `#` is refused there as well. The seal is the
  platform's nonce over the settings text: on a platform that has **no nonce generator** (Joget then
  verifies every nonce a request sends, and gives back unencrypted text as it came) the service
  opens nothing and answers no search, of a statement or of a table, since it could not tell a
  page's own text from this server's. On a platform with a nonce generator and no data encryption
  the sealed settings cannot be changed by a page but can be read in it.

**What a statement that needs the person's context must do instead.** A person's input reaches a
search as a **bound parameter only**, and the search binds exactly one: what was typed, compared
with `exactColumn` or `fragmentColumn`. A statement cannot take a request's parameter, a form's
value or the current user's name; write a statement that needs none (expose the column and let the
search's own bound condition filter on it). A search that must be narrowed by who is asking needs a
second bound parameter, which the element does not offer yet.

**What one `SELECT` can still do is the administrator's.** The refusals keep the statement to one
`SELECT`; they do not read the functions it calls. A `SELECT` can call a function with effects
(PostgreSQL: `setval`, `pg_advisory_lock`, `dblink_exec` where installed; MySQL: `GET_LOCK`,
`SLEEP`), and it can read any table the platform's database user can read. Both are bounded by the
rights the administrator grants that database user, and by who may edit the application's forms.

The tests: `mvn test` (the Java, over an in-memory database) and
`node --test src/test/js/record-search.test.js` (the page's script).

## Project Structure

```
joget-smart-search/
├── pom.xml
├── src/main/java/global/govstack/smartsearch/
│   ├── Activator.java                    # OSGi bundle activator
│   ├── element/
│   │   ├── SmartSearchElement.java       # Form element
│   │   └── SmartSearchResources.java     # Static file server
│   ├── api/
│   │   └── SmartSearchApiPlugin.java     # REST API endpoints
│   └── service/
│       ├── FarmerSearchService.java      # Core search logic
│       └── FuzzyMatchService.java        # Fuzzy matching (Levenshtein/Soundex)
├── src/main/resources/
│   ├── properties/
│   │   ├── SmartSearchElement.json       # Form element config
│   │   └── SmartSearchApiPlugin.json     # API config
│   ├── sql/
│   │   ├── populate-index.sql            # Index population SQL
│   │   └── test-data.sql                 # Test data
│   ├── static/
│   │   ├── smart-search.css              # Styles
│   │   └── smart-search.js               # JavaScript
│   └── templates/
│       └── SmartSearchElement.ftl        # FreeMarker template
└── database/
    └── schema.sql                        # Database DDL (use smart-search-ddl.sql)
```

## Installation

### Prerequisites

1. Joget DX8/DX9 Enterprise Edition
2. API Builder plugin installed and configured
3. Database view created (see Database Setup below)

### Build

```bash
cd joget-smart-search
mvn clean package
```

### Deploy

1. Copy `target/joget-smart-search-8.1-SNAPSHOT.jar` to Joget's plugins folder
2. Restart Joget or upload via Plugin Manager

### Database Setup

Create the `v_farmer_search` view that the plugin queries. Adjust table names to match your Joget forms.

**PostgreSQL (Azure compatible):**
```sql
CREATE OR REPLACE VIEW v_farmer_search AS
SELECT
    bi.id,
    bi.c_national_id,
    REGEXP_REPLACE(bi.c_mobile_number, '[^0-9]', '', 'g') AS c_phone_normalized,
    bi.c_mobile_number AS c_phone_display,
    bi.c_first_name,
    bi.c_last_name,
    bi.c_gender,
    bi.c_date_of_birth,
    loc.c_district AS c_district_code,
    d.c_name AS c_district_name,
    loc.c_village,
    loc.c_communityCouncil AS c_community_council,
    bi.c_cooperative_name,
    LOWER(CONCAT_WS(' ', TRIM(bi.c_first_name), TRIM(bi.c_last_name))) AS c_search_name,
    NULL AS c_name_soundex,  -- Set to NULL if fuzzystrmatch not available
    fr.id AS c_source_record_id
FROM app_fd_farmerBasicInfo bi
INNER JOIN app_fd_farms_registry fr ON bi.c_parent_id = fr.id
LEFT JOIN app_fd_farm_location loc ON loc.c_parent_id = fr.id
LEFT JOIN app_fd_md03district d ON loc.c_district = d.c_code;
```

**Optional: Enable Soundex (requires fuzzystrmatch extension):**
```sql
CREATE EXTENSION IF NOT EXISTS fuzzystrmatch;
-- Then replace NULL AS c_name_soundex with:
-- CONCAT_WS(' ', soundex(bi.c_first_name), soundex(bi.c_last_name)) AS c_name_soundex
```

**Recommended: Enable pg_trgm for fuzzy name matching (finds "Tabo" when searching "Thabo"):**
```sql
-- Enable the extension (may require Azure portal allow-listing first)
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Create index for faster fuzzy searches
CREATE INDEX idx_farmer_search_name_trgm
ON app_fd_farmerBasicInfo
USING gin((LOWER(c_first_name || ' ' || c_last_name)) gin_trgm_ops);
```

### API Builder Setup

1. Go to **Settings → API Builder** in Joget
2. Create a new API with:
   - **API ID**: `fss` (or any ID)
   - **Plugin**: Select "Smart Farmer Search API"
3. Note the API ID and Key for form element configuration

## API Endpoints

### POST /jw/api/fss/fss/search

Main search endpoint.

**Request:**
```json
{
  "criteria": {
    "nationalId": null,
    "phone": null,
    "name": "Mamosa",
    "districtCode": "BER",
    "village": "Ha Matala",
    "communityCouncil": null,
    "partialId": null,
    "partialPhone": null
  },
  "limit": 20
}
```

**Response:**
```json
{
  "success": true,
  "resultType": "CRITERIA_MATCH",
  "totalCount": 3,
  "farmers": [
    {
      "id": "TEST001",
      "nationalId": "1234567890123",
      "nationalIdMasked": "...0123",
      "firstName": "Mamosa",
      "lastName": "Motlomelo",
      "gender": "Female",
      "dateOfBirth": "1985-03-15",
      "phone": "+26622123456",
      "phoneMasked": "...3456",
      "districtCode": "BER",
      "districtName": "Berea",
      "village": "Ha Matala",
      "relevanceScore": 95
    }
  ],
  "searchTime": 45
}
```

### GET /jw/api/fss/fss/lookup/{id}

Get single farmer by index ID.

### GET /jw/api/fss/fss/villages?district={code}&q={query}

Villages autocomplete.

### GET /jw/api/fss/fss/search/byNationalId/{nationalId}

Exact match by national ID.

### GET /jw/api/fss/fss/search/byPhone/{phone}

Exact match by phone number.

## Testing

### cURL Examples

```bash
# Exact ID search
curl -X POST http://localhost:8080/jw/api/fss/fss/search \
  -H "Content-Type: application/json" \
  -H "api_id: YOUR_API_ID" \
  -H "api_key: YOUR_API_KEY" \
  -d '{"criteria":{"nationalId":"123456789"}}'

# Name search with district filter
curl -X POST http://localhost:8080/jw/api/fss/fss/search \
  -H "Content-Type: application/json" \
  -H "api_id: YOUR_API_ID" \
  -H "api_key: YOUR_API_KEY" \
  -d '{"criteria":{"name":"Mamosa","districtCode":"BER"}}'

# Fuzzy name search (will find "Mohapi" when searching "Mohape")
curl -X POST http://localhost:8080/jw/api/fss/fss/search \
  -H "Content-Type: application/json" \
  -H "api_id: YOUR_API_ID" \
  -H "api_key: YOUR_API_KEY" \
  -d '{"criteria":{"name":"Mohape"}}'

# Villages autocomplete
curl "http://localhost:8080/jw/api/fss/fss/villages?district=BER" \
  -H "api_id: YOUR_API_ID" \
  -H "api_key: YOUR_API_KEY"
```

## Implementation Phases

- [x] **Phase 1**: Project skeleton, form element, static resources
- [x] **Phase 2**: Core services (FarmerSearchService, FuzzyMatchService, REST API)
- [x] **Phase 3**: Full UI implementation (JavaScript search component)
- [x] **Phase 4**: Statistics service, confidence engine
- [x] **Phase 5**: Criteria builder, village autocomplete
- [x] **Phase 6**: Offline support, recent farmers, configurable patterns, auto-select

See `docs/PHASE*_IMPLEMENTATION.md` for detailed implementation notes.

## Plugin Configuration

The form element has several configuration sections:

### Basic Settings

| Property | Description | Default |
|----------|-------------|---------|
| Field ID | Form field identifier | `farmerId` |
| Value to Store | Which value to save (nationalId/id/phone) | `nationalId` |
| Label | Display label | `Select Farmer` |
| Required | Make selection mandatory | `false` |
| Display Mode | popup or inline | `popup` |

### Input Detection

| Property | Description | Default |
|----------|-------------|---------|
| National ID Pattern | Regex for ID detection | `^\d{9,13}$` |
| National ID Min Length | Min digits for ID | `4` |
| Phone Pattern | Regex for phone detection | `^\+?\d{8,}$` |
| Phone Min Length | Min digits for phone | `8` |

### Auto-Select Behavior

| Property | Description | Default |
|----------|-------------|---------|
| Auto-Select Single Result | Auto-select on exact match | `true` |
| Auto-Select Min Score | Minimum score for auto-select | `90` |
| Show Notification | Show toast on auto-select | `true` |

### API Configuration

| Property | Description | Default |
|----------|-------------|---------|
| API Base URL | Base URL for API | `/jw/api/fss` |
| API ID | API Builder authentication ID | (required) |
| API Key | API Builder authentication key | (required) |

## Architecture Principles

1. **Database**: Indexing only, no business logic
2. **Application**: All search logic, scoring, fuzzy matching in Java
3. **Client**: Confidence estimation, offline stats cache
4. **Configuration**: Everything domain-specific is parameterized

## Search Algorithm

1. Check for exact match fields (nationalId, phone) → instant result
2. Build parameterized SQL query with filters:
   - Name matching uses: LIKE, pg_trgm `similarity()` > 0.3, and Soundex (if available)
   - pg_trgm compares against first_name and last_name separately for better accuracy
3. Execute query, get raw results (up to 50)
4. Score and rank in application layer:
   - Base score: 50
   - Exact name match: +50
   - Levenshtein penalty: -5 per edit distance
   - Soundex match bonus: +15
   - Prefix match bonus: +20
   - Village match: +10
   - District match: +5
5. Return top 20 sorted by relevance

## License

Apache 2.0
