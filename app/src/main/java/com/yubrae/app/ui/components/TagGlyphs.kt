package com.yubrae.app.ui.components

internal fun LedgerGlyphs.tags() {
    // 购物与本地生活平台
    glyph("tag_pdd") {
        solid("M12 21C9 18 2 14 2 9C2 3 9 2 12 6C15 2 22 3 22 9C22 14 15 18 12 21Z")
        white("M5 8H8V11H5ZM10 8H13V11H10ZM15 8H18V11H15ZM10 13H13V16H10Z")
        accent("M14 12H16V14H14Z")
    }
    glyph("tag_taobao") {
        solid("M5 4H19L21 18Q21 21 18 21H6Q3 21 3 18Z")
        white("M6.5 8H9.5V10C9.5 14 14.5 14 14.5 10V8H17.5V10C17.5 18 6.5 18 6.5 10Z")
    }
    glyph("tag_jd") {
        solid("M4 13Q1 14 2.5 9Q4 4 9 5H15Q20 4 21.5 9Q23 14 20 13L12 12Z")
        shape("M5 12C5 2 19 2 19 12C21 20 16 21 12 20C8 21 3 20 5 12Z")
        ink("M9 14Q12 13 15 14Q15 16 12 17.5Q9 16 9 14Z")
        line("M9 10V11M15 10V11")
    }
    glyph("tag_meituan") {
        line("M9 7L6 2M15 7L18 2")
        solid("M3 15V13C3 2 21 2 21 13V15H19V18Q19 21 16 21H8Q5 21 5 18V15Z")
        ink("M2 12H22V15H2Z")
        line("M10 17V18M14 17V18")
    }
    glyph("tag_ele") {
        solid("M2 12C2 -1 22 -1 22 12C22 25 2 25 2 12Z")
        white("M18 13H9Q10 17 15 14L17 16Q15 18 12 18C4 18 4 6 12 6Q18 6 18 13Z")
        fill("M9 10.5H15Q12 6.5 9 10.5Z")
    }
    glyph("tag_douyin") {
        solid("M7 2H17Q22 2 22 7V17Q22 22 17 22H7Q2 22 2 17V7Q2 2 7 2Z")
        accent("M11 5H14Q14 8 17 8V11L14 10V15C14 21 5 21 5 15Q5 11 10 11V14Q8 14 8 15C8 17 11 17 11 15Z")
        white("M12.5 5H15Q15 7.5 18.5 7.5V10Q16 10 15 9V14.5C15 20 6.5 20 6.5 14.5Q6.5 10.5 11 10.5V13Q9 13 9 14.5C9 17 12.5 17 12.5 14.5Z")
    }
    glyph("tag_xhs") {
        solid("M7 3H20V21H7Q4 21 4 18V6Q4 3 7 3Z")
        shape("M7 17H20V21H7C3 21 3 17 7 17Z")
        white("M9 4H14V13L11.5 11L9 13Z")
    }
    glyph("tag_dewu") {
        shape("M4 9H20V20H4Z")
        solid("M2 4H22V10H2Z")
        fill("M7 15L9 13L11 15L15 11L17 13L11 19Z")
    }
    glyph("tag_vipshop") {
        solid("M12 2L22 7L20 16L12 22L4 16L2 7Z")
        white("M5.5 7H9L12 14L15 7H18.5L13.5 17H10.5Z")
    }
    glyph("tag_hema") {
        solid("M5 13C5 11 5 10 6 9Q1 4 6 3Q9 3 9 6Q12 5 15 6Q15 3 18 3Q23 4 18 9Q19 10 19 13Z")
        shape("M3 16Q3 12 9 12H15Q21 12 21 16Q21 21 15 21H9Q3 21 3 16Z")
        line("M9 9.5H9.2M15 9.5H15.2M7 16V17M17 16V17")
    }
    glyph("tag_sams") {
        solid("M12 2L22 12L12 22L2 12Z")
        accent("M11.5 3.5L16 8L7.5 16.5L3 12Z")
        white("M7 12L12 7L17 12L12 17Z")
    }

    // 渠道与场景
    glyph("tag_offline") {
        solid("M12 22Q4 15 4 10C4 0 20 0 20 10Q20 15 12 22Z")
        white("M9 10C9 6 15 6 15 10C15 14 9 14 9 10Z")
    }
    glyph("tag_crossborder") {
        solid("M2 12C2 -1 22 -1 22 12C22 25 2 25 2 12Z")
        shape("M12 2C7 6 7 18 12 22C17 18 17 6 12 2Z")
        line("M2 12H22")
    }
    glyph("tag_commute") {
        solid("M2 6H14V3L22 10H2Z")
        shape("M22 18H10V21L2 14H22Z")
    }
    glyph("tag_businesstrip") {
        line("M9 8V3H15V8M8 19V22M16 19V22")
        solid("M8 7H16Q19 7 19 10V17Q19 20 16 20H8Q5 20 5 17V10Q5 7 8 7Z")
        shine("M10 11V16M14 11V16")
    }
    glyph("tag_travel") {
        line("M3 21Q10 17 21 21M11 19Q10 13 13 8")
        solid("M13 8C8 3 3 6 2 11Q7 8 10 10Q7 11 7 16Q12 14 13 10Q14 13 20 14Q20 10 16 8Q18 7 22 8Q18 1 13 8Z")
        accent("M4 5C4 1 10 1 10 5C10 9 4 9 4 5Z")
    }
    glyph("tag_stockup") {
        shape("M3 12V5H11V12ZM13 12V3H21V12Z")
        solid("M2 11H22L20 21H4Z")
        shine("M9 15H15")
    }

    // 消费属性
    glyph("tag_essential") {
        solid("M7 3H17Q21 3 21 7V17Q21 21 17 21H7Q3 21 3 17V7Q3 3 7 3Z")
        white("M5.5 12L8 9.5L11 12.5L16 7.5L18.5 10L11 17.5Z")
    }
    glyph("tag_installment") {
        shape("M3 6H21V20H3Z")
        solid("M3 5H21V10H3Z")
        line("M7 3V7M17 3V7M9 10V20M15 10V20")
    }
    glyph("tag_discount") {
        solid("M12 2L15 5H19V9L22 12L19 15V19H15L12 22L9 19H5V15L2 12L5 9V5H9Z")
        white("M7 15.5L8.5 17L17 8.5L15.5 7ZM7 9C7 6.5 11 6.5 11 9C11 11.5 7 11.5 7 9ZM13 15C13 12.5 17 12.5 17 15C17 17.5 13 17.5 13 15Z")
    }
    glyph("tag_impulse") {
        solid("M11 2Q17 5 16 11L19 8C25 22 7 26 4 17Q2 12 8 7L9 12Q12 9 11 2Z")
        white("M12 20Q7 19 12 12Q17 19 12 20Z")
    }
    glyph("tag_large") {
        solid("M2 6H22V19H2Z")
        line("M2 15H22")
        shape("M9 5H15V20H9Z")
        shine("M5 10H6M18 10H19")
    }

    // 对象与账务
    glyph("tag_self") {
        solid("M7 8C7 1 17 1 17 8C17 15 7 15 7 8Z")
        shape("M3 21C3 11 21 11 21 21Z")
    }
    glyph("tag_family") {
        solid("M2 10L12 2L22 10H20V21H4V10Z")
        white("M12 18C2 12 10 8 12 12C14 8 22 12 12 18Z")
    }
    glyph("tag_partner") {
        solid("M2 14C2 5 15 5 15 14C15 23 2 23 2 14Z")
        white("M5 14C5 9.5 12 9.5 12 14C12 18.5 5 18.5 5 14Z")
        shape("M9 14C9 5 22 5 22 14C22 23 9 23 9 14Z")
        line("M12.5 14C12.5 10 18.5 10 18.5 14C18.5 18 12.5 18 12.5 14Z")
        solid("M12 3H19L15.5 8Z")
    }
    glyph("tag_aa") {
        solid("M10 3V21C0 20 0 4 10 3Z")
        shape("M14 3V21C24 20 24 4 14 3Z")
    }
    glyph("tag_taxdeduct") {
        shape("M4 3H17V20L14 18L11 20L8 18L4 20Z")
        line("M8 7H13M8 11H10")
        solid("M11 16C11 9 22 9 22 16C22 23 11 23 11 16Z")
        shine("M14 16H19")
    }
    glyph("tag_renovation") {
        line("M17 7H21V12L12 15V17")
        solid("M4 3H16Q18 3 18 5V9Q18 11 16 11H4Q2 11 2 9V5Q2 3 4 3Z")
        shape("M10 15H14V21H10Z")
        shine("M5 6H11")
    }
}
