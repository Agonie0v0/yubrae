// Run node ios/scripts/export-glyphs.mjs after changing the Android glyphs or catalog.
// The checked-in resource keeps Xcode builds independent of Node and the Android SDK.
import assert from 'node:assert/strict'
import { readFileSync, readdirSync, writeFileSync } from 'node:fs'

const android = new URL('../../app/src/main/java/com/yubrae/app/', import.meta.url)
const components = new URL('ui/components/', android)
const read = url => readFileSync(url, 'utf8').replaceAll('\r\n', '\n')
const catalog = read(new URL('domain/PresetCatalog.kt', android))
const ledger = read(new URL('LedgerGlyphs.kt', components))
const selector = read(new URL('CartoonCategoryIcons.kt', components))
const output = new URL('../Yubrae/Resources/LedgerGlyphs.json', import.meta.url)

function pairs(text) {
    return Array.from(text.matchAll(/"(\w+)" to "([^"]+)"/g), ([, key, title]) => [key, title])
}

const aliases = Object.fromEntries(pairs(selector.match(/legacyKeys = mapOf\(([^)]+)\)/)[1]))
const extras = new Map()
for (const [, parent, items] of ledger.matchAll(/"(\w+)" to listOf\(([^)]+)\)/g)) {
    extras.set(parent, pairs(items))
}
const categories = []
const tags = []
const family = new Map()
for (const [, title, key, body] of catalog.matchAll(/Group\("([^"]+)", "(\w+)"[^\n]*children = listOf\(([\s\S]*?)\n +\)\)/g)) {
    const children = Array.from(body.matchAll(/Child\("([^"]+)", "(\w+)"/g), ([, label, icon]) => [icon, label])
    const items = [[key, title], ...children, ...(extras.get(key) ?? [])]
    for (const [icon] of items) family.set(icon, key)
    categories.push(...items)
}
for (const [, title, key] of catalog.matchAll(/Tag\("([^"]+)", "(\w+)"/g)) tags.push([key, title])
tags.push(...pairs(ledger.match(/extraTagIcons = listOf\(([^)]+)\)/)[1]))

const palettes = {}
for (const [, name, light, base, accent] of ledger.matchAll(/([A-Z]+)\(0xFF([\dA-F]{6}), 0xFF([\dA-F]{6}), 0xFF([\dA-F]{6})\)/g)) {
    const rgb = hex => parseInt(hex, 16)
    palettes[name] = { light: rgb(light), base: rgb(base), accent: rgb(accent) }
}
const colors = new Map()
for (const [, keys, name] of ledger.matchAll(/^ +(".*") -> (\w+)$/gm)) {
    for (const [, key] of keys.matchAll(/"(\w+)"/g)) colors.set(key, name)
}
const defaultPalette = ledger.match(/else -> ([A-Z]+)/)[1]

// Only explicit absolute commands are used. Validate operands before shipping the resource.
const arity = { M: 2, L: 2, H: 1, V: 1, Q: 4, C: 6, Z: 0 }
const styles = new Set(['solid', 'fill', 'soft', 'pale', 'accent', 'white', 'ink', 'line', 'rim', 'shine'])
function parsePath(path) {
    const tokens = path.match(/[A-Za-z]|-?(?:\d*\.)?\d+/g)
    assert.equal(tokens.join(''), path.replace(/[\s,]/g, ''), path)
    assert.equal(tokens[0], 'M', path)
    for (let i = 0; i < tokens.length;) {
        const count = arity[tokens[i++]]
        assert.ok(count !== undefined, path)
        for (let n = 0; n < count; n++) assert.ok(Number.isFinite(Number(tokens[i++])), path)
    }
    return tokens.join(' ')
}

const glyphs = {}
for (const file of readdirSync(components).sort()) {
    if (!file.endsWith('Glyphs.kt') || file === 'LedgerGlyphs.kt') continue
    const source = read(new URL(file, components))
    for (const [, key, body] of source.matchAll(/glyph\("(\w+)"\)\s*\{([^}]+)\}/g)) {
        assert.ok(!glyphs[key], 'Duplicate glyph ' + key)
        const palette = colors.get(family.get(key) ?? key) ?? defaultPalette
        assert.ok(palettes[palette], key)
        const layers = []
        for (const [, style, path] of body.matchAll(/(\w+)\("([^"]+)"\)/g)) {
            assert.ok(styles.has(style), style)
            layers.push({ style, path: parsePath(path) })
        }
        assert.ok(layers.length && layers.length === body.split('(').length - 1, key)
        glyphs[key] = { palette, layers }
    }
}

const categoryKeys = categories.map(([key]) => key)
const tagKeys = tags.map(([key]) => key)
assert.equal(new Set(categoryKeys).size, categories.length)
assert.equal(new Set(tagKeys).size, tags.length)
assert.deepEqual(new Set(Object.keys(glyphs)), new Set([...categoryKeys, ...tagKeys]))
for (const key of Object.values(aliases)) assert.ok(glyphs[key], key)
const index = {
    categoryKeys, tagKeys, titles: Object.fromEntries(categories), tagTitles: Object.fromEntries(tags),
    aliases, palettes
}
const entries = obj => Object.entries(obj).map(([key, value]) => JSON.stringify(key) + ': ' + JSON.stringify(value))
const resource = '{\n  ' + entries(index).join(',\n  ') + ',\n  "glyphs": {\n    ' + entries(glyphs).join(',\n    ') + '\n  }\n}\n'
if (process.argv.includes('--check')) {
    assert.ok(read(output) === resource, 'Stale glyphs. Run node ios/scripts/export-glyphs.mjs')
} else {
    writeFileSync(output, resource)
}
console.log('LedgerGlyphs.json', Object.keys(glyphs).length, 'glyphs,', categories.length, 'category and', tags.length, 'tag options')
