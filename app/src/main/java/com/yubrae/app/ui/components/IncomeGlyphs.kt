package com.yubrae.app.ui.components

internal fun LedgerGlyphs.income() {
    // 工资 · 公文包、薪资、加班、年终奖
    glyph("work") {
        line("M8 7 V5 Q8 3 10 3 H14 Q16 3 16 5 V7")
        solid("M3 9 H21 V18 Q21 21 18 21 H6 Q3 21 3 18 Z")
        shape("M5 6.5 H19 Q22 6.5 22 9 V12 Q12 16 2 12 V9 Q2 6.5 5 6.5 Z")
        ink("M9.5 12 H14.5 V15 Q14.5 17 12 17 Q9.5 17 9.5 15 Z")
        accent("M11 13.5 H13 V15.5 H11 Z")
    }
    glyph("payments") {
        line("M4 17 L4.5 18.5 Q5 20.5 7 20 L21 17.5")
        solid("M4 4.5 H20 Q22 4.5 22 6.5 V14 Q22 16 20 16 H4 Q2 16 2 14 V6.5 Q2 4.5 4 4.5 Z")
        shape("M12 6.5 C16.5 6.5 16.5 14 12 14 C7.5 14 7.5 6.5 12 6.5 Z")
        shine("M5.5 9.5 V11 M18.5 9.5 V11")
    }
    glyph("schedule") {
        shape("M11 4 C23 4 23 22 11 22 C-1 22 -1 4 11 4 Z")
        line("M11 8 V13 L7 15")
        solid("M17.5 2 Q11.5 3 13 8 C14.5 12.5 21 12 22 7.5 Q16 8.5 17.5 2 Z")
    }
    glyph("emoji_events") {
        line("M6 6 H2 Q2 12 8 12 M18 6 H22 Q22 12 16 12 M12 14 V18")
        solid("M5.5 3 H18.5 Q18 14.5 12 14.5 Q6 14.5 5.5 3 Z")
        accent("M12 4.5 Q12.5 7 15.5 8 Q12.5 8.5 12 11.5 Q11.5 8.5 8.5 8 Q11.5 7 12 4.5 Z")
        shape("M9 17.5 H15 L17 21 H7 Z")
    }

    // 奖金补贴 · 星章、绩效、补贴券、节庆灯笼
    glyph("star") {
        solid("M7 11 H17 L20 21 L15 19 L12 22 L9 19 L4 21 Z")
        shape("M12 2 C21.5 2 21.5 16 12 16 C2.5 16 2.5 2 12 2 Z")
        fill("M12 4 L13.5 7.2 L17 7.8 L14.5 10.3 L15 13.5 L12 12 L9 13.5 L9.5 10.3 L7 7.8 L10.5 7.2 Z")
    }
    glyph("bar_chart") {
        shape("M3 21 V14 H9 V9 H15 V4 H21 V21 Z")
        fill("M10 10 H14 V20 H10 Z M16 5 H20 V20 H16 Z")
        line("M9 14 V21 M15 9 V21")
        accent("M6 2 Q6.5 5 10 6 Q6.5 6.5 6 10 Q5.5 6.5 2 6 Q5.5 5 6 2 Z")
    }
    glyph("commute_allowance") {
        shape("M3 5 H21 V9 Q16 12 21 15 V19 H3 V15 Q8 12 3 9 Z")
        solid("M3 5 H15 V19 H3 V15 Q8 12 3 9 Z")
        shine("M10 9 V15 M7.5 12 H12.5")
    }
    glyph("cake") {
        line("M8 2 H16 M12 2 V5 M8 18 H16 M12 18 V22")
        solid("M10 4 H14 C24 4 24 16 14 16 H10 C0 16 0 4 10 4 Z")
        accent("M12 5 C16 5 16 15 12 15 C8 15 8 5 12 5 Z")
    }

    // 投资 · 上行走势、股基、利息、分红、汇兑
    glyph("trending_up") {
        fill("M3 16 L9 10 L13 14 L21 6 V18 Q21 20 19 20 H5 Q3 20 3 18 Z")
        line("M2 14 L9 7 L13 11 L20 4 M14.5 4 H21 V10.5 M3 20 H21")
    }
    glyph("candlestick_chart") {
        line("M5 8 V21 M12 5 V18 M19 2 V15")
        solid("M3 11 H7 V18 H3 Z M17 5 H21 V11 H17 Z")
        shape("M10 8 H14 V14 H10 Z")
    }
    glyph("savings") {
        line("M5 11 Q2 11 2 8")
        solid("M4 13 Q4 7 12 7 H14 L18 4 V9 L20 11 H22 V16 L18 17 L17 21 H14 L13 19 H10 L9 21 H6 V18 Q4 16 4 13 Z")
        accent("M9 2 C13 2 13 7.5 9 7.5 C5 7.5 5 2 9 2 Z")
        line("M6.5 8 H11.5 M16.5 12 V12.5")
    }
    glyph("pie_chart") {
        solid("M10 4 V14 H20 C19 23 6 25 3 16 Q0 7 10 4 Z")
        shape("M14 2 Q21 3 22 10 H14 Z")
        line("M10 14 L16.5 20")
    }
    glyph("monetization_on") {
        line("M2 7 Q6 1 13 2 M2 3 V7 H6 M22 17 Q18 23 11 22 M22 21 V17 H18")
        solid("M12 4.5 C22 4.5 22 19.5 12 19.5 C2 19.5 2 4.5 12 4.5 Z")
        shine("M14.5 9 H11 Q9 9 9.5 11 Q10 12 12.5 12 Q15 12 14.5 14 Q14.5 15 13 15 H9.5 M12 7.5 V9 M12 15 V16.5")
    }

    // 报销退款 · 返还、票据、退件、理赔
    glyph("replay") {
        line("M8 2 L3 7 L8 12 M3 7 H14 Q22 7 22 15 Q22 20 17 20 H13")
        solid("M9 10 C17 10 17 22 9 22 C1 22 1 10 9 10 Z")
        shine("M7 13.5 L9 15.5 L11 13.5 M7 16.5 H11 M9 15.5 V19")
    }
    glyph("receipt_long") {
        shape("M5 2 L8.5 4 L12 2 L15.5 4 L19 2 V18 H5 Z")
        line("M9 8 H15 M9 12 H13")
        solid("M2 16 H16 Q15.5 21 19 21 H6 Q2 21 2 16 Z")
        line("M19 21 Q22 21 22 17 H19")
    }
    glyph("refund_parcel") {
        solid("M2.5 10 L7 4 H17 L21.5 10 V20 H2.5 Z")
        shape("M2.5 10 L7 4 H17 L21.5 10 Z")
        line("M12 4 V10")
        shine("M8 15 H16 M10.5 12.5 L8 15 L10.5 17.5")
    }
    glyph("request_quote") {
        shape("M3 2 H14 L18 6 V19 H3 Z")
        line("M6 6 H10 M6 10 H8")
        solid("M16 8 L22 10 Q22 19 16 22 Q10 19 10 10 Z")
        shine("M13.5 14 L15.5 16 L18.5 13")
    }

    // 副业 · 接单钢笔、远程项目、创作、闲置转卖
    glyph("business_center") {
        solid("M3 21 L6 9 L14 6 L18 10 L15 18 Z")
        shape("M12 6 L16 2 L22 8 L18 12 Z")
        line("M3 21 L9 15")
        white("M10.5 11 C14 11 14 16 10.5 16 C7 16 7 11 10.5 11 Z")
        line("M13 21 H21")
    }
    glyph("desktop_windows") {
        line("M12 17 V21 M7 21 H17")
        solid("M5 3 H19 Q22 3 22 6 V14 Q22 17 19 17 H5 Q2 17 2 14 V6 Q2 3 5 3 Z")
        shine("M9 7 L6 10 L9 13 M15 7 L18 10 L15 13")
    }
    glyph("mic") {
        solid("M8 6 C8 0.5 16 0.5 16 6 V11 C16 16.5 8 16.5 8 11 Z")
        shine("M9 7 H11 M9 10 H11")
        line("M4.5 11 C4.5 20.5 19.5 20.5 19.5 11 M12 18 V22 M8 22 H16")
    }
    glyph("sell") {
        solid("M3 5 Q3 3 5 3 H12 L22 13 L13 22 L3 12 Z")
        shape("M8 6 C10.6 6 10.6 10 8 10 C5.4 10 5.4 6 8 6 Z")
        shine("M10 15 L15 10 M13 16.5 L16.5 13")
    }

    // 人情 · 喜结、拆红包、收礼金
    glyph("card_membership") {
        solid("M2 8 H22 V19 Q22 21 20 21 H4 Q2 21 2 19 Z")
        shape("M2 8 H22 L14 15 Q12 17 10 15 Z")
        solid("M12 8 C-3 9 8 -6 12 8 C16 -6 27 9 12 8 Z")
        accent("M12 5.5 C16 5.5 16 11.5 12 11.5 C8 11.5 8 5.5 12 5.5 Z")
    }
    glyph("chat") {
        shape("M6 4 L17 2 L19 12 L8 14 Z")
        accent("M12 5 C16 5 16 11 12 11 C8 11 8 5 12 5 Z")
        solid("M3 8 Q12 14 21 8 V19 Q21 22 18 22 H6 Q3 22 3 19 Z")
        accent("M12 13 C16.5 13 16.5 20 12 20 C7.5 20 7.5 13 12 13 Z")
    }
    glyph("handshake") {
        solid("M12 12 C-2 5 8 -1 12 4.5 C16 -1 26 5 12 12 Z")
        shape("M3 13 H8 L14 15 L20 13 Q22 12 22 15 L14 21 H3 Z")
        line("M10 17 H14 Q16 17 14 15")
        solid("M2 12 H6 V22 H2 Z")
    }

    // 经营 · 沿街店铺、收银机、出租公寓
    glyph("storefront") {
        shape("M4 9 H20 V21 H4 Z")
        fill("M7 14 H12 V20 H7 Z")
        line("M15 15 H17")
        solid("M5 3 H19 L22 9 C22 12.5 16 12.5 16 9 C16 12.5 8 12.5 8 9 C8 12.5 2 12.5 2 9 Z")
        white("M10 4 H14 L15 9 Q12 12.5 9 9 Z")
    }
    glyph("point_of_sale") {
        shape("M6 4 Q6 2 8 2 H16 Q18 2 18 4 V9 H6 Z")
        line("M10 5.5 H14")
        solid("M5 9 H19 L22 16 V21 H2 V16 Z")
        line("M2 16 H22")
        shine("M7 12.5 V12.6 M12 12.5 V12.6 M17 12.5 V12.6 M10 18.5 H14")
    }
    glyph("corporate_fare") {
        solid("M4 21 V5 L15 2 V21 Z")
        shine("M8 8 H11 M8 12 H11 M8 16 H11")
        shape("M15 9 L21 11 V21 H15 Z")
        line("M2 21 H22")
    }

    // 政策 · 公共机构、住房公积金、税款核算、消费券
    glyph("account_balance") {
        shape("M3 8 L12 2 L21 8 Z")
        solid("M5 8 H9 V18 H5 Z M15 8 H19 V18 H15 Z")
        shape("M4 18 H20 L22 21 H2 Z")
    }
    glyph("badge") {
        solid("M5 4 H19 Q22 4 22 7 V17 Q22 20 19 20 H5 Q2 20 2 17 V7 Q2 4 5 4 Z")
        white("M4.5 12 L9 8 L13.5 12 H12.5 V16 H10 V13 H8 V16 H5.5 V12 Z")
        shine("M16 10 H19 M16 14 H18")
    }
    glyph("calculate") {
        shape("M7 2 H17 Q20 2 20 5 V19 Q20 22 17 22 H7 Q4 22 4 19 V5 Q4 2 7 2 Z")
        solid("M4 9 V5 Q4 2 7 2 H17 Q20 2 20 5 V9 Z")
        line("M8 13 H9 M8 17.5 H9 M12 13 H13 M12 17.5 H13 M16.5 13 V17.5")
        shine("M13 5.5 H16")
    }
    glyph("local_offer") {
        solid("M3 6 L19 3 L20 8 L4 12 Z")
        shape("M2 8 H22 V12 Q18 14 22 16 V20 H2 V16 Q6 14 2 12 Z")
        line("M9.5 17 L14.5 11 M9 11.5 V12 M15 16 V16.5")
    }

    glyph("attach_money") {
        shape("M9 7 L6 2 Q10 4 12 2 Q14 4 18 2 L15 7 Z")
        solid("M9 7 H15 C24 13 24 22 16 22 H8 C0 22 0 13 9 7 Z")
        line("M8 7 H16")
        shine("M12 11.5 V18 M9 15 H15")
    }
}
