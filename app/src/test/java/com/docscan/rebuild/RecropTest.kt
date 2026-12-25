package com.docscan.rebuild

import com.docscan.rebuild.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/** 1.4.4: what is hidden, erased or drawn on a page stays on its spot of the photo when the crop moves or the page is split. */
class RecropTest {
    private val wide = 4000; private val high = 3000
    // Photographed at an angle: the far (right) edge is about three quarters of the near one.
    private val angled = Frame(listOf(Vertex(.1f, .1f), Vertex(.9f, .2f), Vertex(.9f, .8f), Vertex(.1f, .9f)))
    private val tighter = Frame(listOf(Vertex(.2f, .16f), Vertex(.85f, .24f), Vertex(.88f, .75f), Vertex(.15f, .8f)))

    /** Where [v] of the page [r] is on the photo. */
    private fun onPhoto(r: EditRecipe, v: Vertex): Vertex {
        var p = v; repeat(r.turns) { p = Vertex(p.y, 1f - p.x) }
        val h = Homography.apply(Homography.of(r.frame), p.x.toDouble(), p.y.toDouble()); return Vertex((h[0] / h[2]).toFloat(), (h[1] / h[2]).toFloat())
    }
    private fun onPage(r: EditRecipe, photo: Vertex): Vertex {
        val h = Homography.apply(Homography.inverse(Homography.of(r.frame)), photo.x.toDouble(), photo.y.toDouble())
        var p = Vertex((h[0] / h[2]).toFloat(), (h[1] / h[2]).toFloat()); repeat(r.turns) { p = Vertex(1f - p.y, p.x) }; return p
    }
    private fun spots(m: HideMark) = (0..10).flatMap { i -> (0..10).map { j -> Vertex(m.a.x + (m.b.x - m.a.x) * i / 10, m.a.y + (m.b.y - m.a.y) * j / 10) } }

    @Test fun theMapTakesCornersToCorners() {
        val h = Homography.of(angled)
        listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to 1.0, 0.0 to 1.0).forEachIndexed { i, (x, y) -> val p = Homography.apply(h, x, y)
            assertEquals(angled.points[i].x, (p[0] / p[2]).toFloat(), 1e-5f); assertEquals(angled.points[i].y, (p[1] / p[2]).toFloat(), 1e-5f) }
    }

    @Test fun whatIsHiddenStaysCoveredByEveryCropAndTurn() {
        val random = Random(7)
        repeat(3000) {
            fun corner(x: Float, y: Float) = Vertex((x + random.nextFloat() * .22f).coerceIn(0f, 1f), (y + random.nextFloat() * .22f).coerceIn(0f, 1f))
            fun frame() = Frame(listOf(corner(0f, 0f), corner(.78f, 0f), corner(.78f, .78f), corner(0f, .78f)))
            val from = frame(); val to = frame(); if (!from.valid() || !to.valid()) return@repeat
            val x = random.nextFloat() * .8f; val y = random.nextFloat() * .9f
            val mark = HideMark(HideKind.BLACK, Vertex(x, y), Vertex(x + .02f + random.nextFloat() * .15f, y + .02f + random.nextFloat() * .06f))
            val before = EditRecipe(frame = from, turns = random.nextInt(4), hides = listOf(mark)); val after = before.recropped(to, wide, high)
            assertTrue(after.valid()); val now = after.hides.single()
            spots(mark).forEach { v -> val p = onPage(after, onPhoto(before, v)); assertTrue("$from -> $to: $v at $p outside $now", p.x in now.a.x..now.b.x && p.y in now.a.y..now.b.y) }
        }
    }

    @Test fun bothHalvesOfASplitPageStayCovered() {
        val random = Random(11)
        repeat(3000) {
            val x = random.nextFloat() * .85f; val y = random.nextFloat() * .9f; val position = .3f + random.nextFloat() * .4f
            val mark = HideMark(HideKind.BLACK, Vertex(x, y), Vertex(x + .02f + random.nextFloat() * .1f, y + .02f + random.nextFloat() * .06f))
            val page = EditRecipe(frame = angled, turns = random.nextInt(4), hides = listOf(mark)); val (left, right) = angled.split(position)
            for ((half, hides) in listOf(left to page.hidesForHalf(position, true), right to page.hidesForHalf(position, false))) {
                val shown = page.copy(frame = half)
                spots(mark).map { onPage(shown, onPhoto(page, it)) }.filter { it.x in 0f..1f && it.y in 0f..1f }
                    .forEach { p -> assertTrue("$p shows on a half", hides.any { p.x in it.a.x..it.b.x && p.y in it.a.y..it.b.y }) }
            }
        }
    }

    @Test fun aHiddenAreaCroppedAwayIsStillHiddenWhenTheCropOpensAgain() {
        val secret = HideMark(HideKind.BLACK, Vertex(.02f, .02f), Vertex(.1f, .06f)); val small = Frame(listOf(Vertex(.6f, .6f), Vertex(.8f, .6f), Vertex(.8f, .8f), Vertex(.6f, .8f)))
        val cropped = EditRecipe(frame = angled, hides = listOf(secret)).recropped(small, wide, high)
        assertTrue(cropped.valid() && cropped.hides.single().b.x < 0f)
        val open = cropped.recropped(angled, wide, high); val back = open.hides.single()
        spots(secret).forEach { assertTrue(it.x in back.a.x..back.b.x && it.y in back.a.y..back.b.y) }
        assertTrue("no wider than needed: $back", back.b.x < .16f && back.b.y < .12f)
    }

    @Test fun aStraightenedPageHidesWithAMargin() {
        val mark = HideMark(HideKind.BLACK, Vertex(.4f, .5f), Vertex(.6f, .53f)); val curve = List(6) { if (it % 3 == 0) .12f else 0f }
        val plain = EditRecipe(frame = angled, hides = listOf(mark)); val bent = plain.copy(edges = curve)
        val a = plain.recropped(tighter, wide, high).hides.single(); val b = bent.recropped(tighter, wide, high).hides.single()
        assertTrue(b.a.y < a.a.y - .025f && b.b.y > a.b.y + .025f)
    }

    @Test fun drawingsTextsAndSignaturesStayOnTheirSpot() {
        val marks = EditRecipe(frame = angled, turns = 1, ink = listOf(InkStroke(listOf(Vertex(.4f, .4f), Vertex(.5f, .45f)), .01f, 0)), texts = listOf(TextMark("hello", .5f, .6f, .04f)),
            shapes = listOf(ShapeMark(ShapeKind.ARROW, Vertex(.3f, .3f), Vertex(.6f, .6f))), erase = listOf(EraseMark(EraseKind.SHAPE, listOf(Vertex(.45f, .55f)), .12f)),
            signatures = listOf(SignatureMark(listOf(listOf(Vertex(0f, 0f), Vertex(1f, 1f))), 3f, x = .4f, y = .5f, width = .2f)))
        val moved = marks.recropped(tighter, wide, high); assertTrue(moved.valid())
        fun same(a: Vertex, b: Vertex) { val p = onPhoto(marks, a); val q = onPhoto(moved, b); assertTrue("$p $q", hypot(p.x - q.x, p.y - q.y) < 1e-4f) }
        same(marks.ink[0].points[1], moved.ink[0].points[1]); same(marks.shapes[0].b, moved.shapes[0].b); same(marks.erase[0].points[0], moved.erase[0].points[0])
        same(Vertex(marks.texts[0].x, marks.texts[0].y), Vertex(moved.texts[0].x, moved.texts[0].y))
        assertTrue("a tighter crop shows marks larger", moved.texts[0].size > .04f && moved.signatures[0].width > .2f)
        // There and back again.
        val back = moved.recropped(angled, wide, high)
        assertEquals(.04f, back.texts[0].size, .001f); assertEquals(.4f, back.signatures[0].x, .002f); assertEquals(.5f, back.signatures[0].y, .002f)
        assertSame(marks, marks.recropped(angled, wide, high))
    }

    @Test fun aStrokeIsCutWhereItLeavesThePage() {
        val line = InkStroke((0..100).map { Vertex(it / 100f, .5f) }, .01f, 0); val left = Frame(listOf(Vertex(0f, 0f), Vertex(.4f, 0f), Vertex(.4f, 1f), Vertex(0f, 1f)))
        val cut = EditRecipe(ink = listOf(line)).recropped(left, wide, high).ink.single()
        assertTrue(cut.points.size in 40..52 && cut.points.all { it.x <= 1.2f } && abs(cut.points[20].x - .5f) < .01f)
    }
}
