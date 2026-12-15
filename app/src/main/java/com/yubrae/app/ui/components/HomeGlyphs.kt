package com.yubrae.app.ui.components

internal fun LedgerGlyphs.household() {
    // 美容、配饰和衣物护理
    glyph("spa") {
        shape("M12 19C5 13 9 7 12 3C15 7 19 13 12 19Z")
        solid("M12 20Q2 20 2 9Q11 10 12 20ZM12 20Q22 20 22 9Q13 10 12 20Z")
        line("M12 20V10")
    }
    glyph("wrist_watch") {
        solid("M8 2H16L17 7V17L16 22H8L7 17V7Z")
        shape("M12 5C21.3 5 21.3 19 12 19C2.7 19 2.7 5 12 5Z")
        line("M12 8V12L15 14M20 11V13")
    }
    glyph("watch") {
        shape("M8 2H16V22H8Z")
        solid("M8 5H16Q19 5 19 8V16Q19 19 16 19H8Q5 19 5 16V8Q5 5 8 5Z")
        line("M20 9V11")
        shine("M7.5 12H10L11.5 9L13.5 15L15 12H16.5")
    }
    glyph("dry_cleaning") {
        line("M9 5C9 1 15 1 15 5Q15 7 12 8V10L21 15Q23 17 20 17H4Q1 17 3 15L12 10")
        solid("M6 14H16V22H6Z")
        shine("M9.5 16.5V19.5")
        accent("M19 3Q19 6 22 6Q19 6 19 9Q19 6 16 6Q19 6 19 3Z")
    }
    glyph("iron") {
        line("M7 6H14Q18 6 19 11M19 8Q22 8 22 4")
        solid("M2 19Q4 10 14 10H19L21 19Z")
        shine("M10 13.5H15")
        shape("M2 17H21V20H2Z")
    }
    glyph("auto_fix_high") {
        shape("M11 9C10 2 16 2 22 2Q22 14 15 13Z")
        fill("M13 6Q14 3 21 3Q21 10 19 10Z")
        solid("M3 18L12 9L15 12L6 21C4 23 1 20 3 18Z")
        line("M9 12L12 15")
        accent("M6 3Q6 7 10 7Q6 7 6 11Q6 7 2 7Q6 7 6 3ZM18 15Q18 18 21 18Q18 18 18 21Q18 18 15 18Q18 18 18 15Z")
    }
    glyph("filter_vintage") {
        shape("M8 3H16V6H14V10H10V6H8Z")
        solid("M7 9H17Q21 9 21 13V18Q21 21 18 21H6Q3 21 3 18V13Q3 9 7 9Z")
        shape("M8 12H16V18H8Z")
        accent("M12 13L15 15L12 17L9 15Z")
        line("M18 5L21 3M18 6L21 8")
    }
    glyph("brush") {
        shape("M9 2H15V12H9Z")
        solid("M6 11H18L19 19Q19 22 16 22H8Q5 22 5 19Z")
        shine("M9 14L8.5 18")
        accent("M19 3Q19 6 22 6Q19 6 19 9Q19 6 16 6Q19 6 19 3Z")
    }

    // 居住与日常用品
    glyph("house_contract") {
        shape("M5 2H19V18Q19 22 15 22H5Z")
        solid("M7.5 9L12 5L16.5 9H15V13H9V9Z")
        solid("M2 17H12Q12 22 16 22H6Q2 22 2 17Z")
        line("M12 12V13")
    }
    glyph("property_fee") {
        shape("M3 21V4Q3 2 5 2H15Q17 2 17 4V21Z")
        line("M7 6H8M12 6H13M7 10H8M12 10H13M7 14H8")
        solid("M16 10C24 10 24 22 16 22C8 22 8 10 16 10Z")
        shine("M14 13.5L16 16L18 13.5M14 16.5H18M16 16V19")
    }
    glyph("household_lamp") {
        line("M12 12V20M17 11V16M7 21H17")
        solid("M8 3H16L21 12H3Z")
        shine("M10 6L8.5 9")
        accent("M17 14.5C19 14.5 19 17.5 17 17.5C15 17.5 15 14.5 17 14.5Z")
    }
    glyph("chair") {
        shape("M5 16V8Q5 4 9 4H15Q19 4 19 8V16Z")
        solid("M2 12C2 8 7 8 7 12V14H17V12C17 8 22 8 22 12V16Q22 19 19 19H5Q2 19 2 16Z")
        line("M6 19V21M18 19V21M12 8V9")
    }
    glyph("bed") {
        shape("M5 15V6Q5 4 7 4H17Q19 4 19 6V15Z")
        line("M7 11Q10 7 12 11Q14 7 17 11M5 17V21M19 17V21")
        solid("M5 11H19L22 15V18H2V15Z")
        shine("M6 14H18")
    }
    glyph("electric_plug") {
        line("M8 3V8M16 3V8M12 16V19Q12 22 8 22H5")
        solid("M5 7H19V10C19 19 5 19 5 10Z")
        line("M3 7H21")
        shine("M8.5 10L9.5 12.5")
    }
    glyph("water_drop") {
        solid("M12 2C9 6 4 10 4 14C4 24.5 20 24.5 20 14C20 10 15 6 12 2Z")
        shine("M8 13Q7 17 11 18")
    }
    glyph("lightbulb") {
        solid("M9 17C9 14 5 14 5 9C5 0 19 0 19 9C19 14 15 14 15 17Z")
        shape("M9 17H15V20Q12 24 9 20Z")
        shine("M10 9L12 11L14 9M12 11V14")
        line("M2 7V8M22 7V8")
    }
    glyph("local_laundry_service") {
        shape("M5 3H12V8H5Z")
        solid("M5 7H15Q20 7 20 12V19Q20 21 18 21H6Q4 21 4 19V9Z")
        shape("M14 11Q17 10 17 13V16H14Z")
        white("M9 10Q6 13 6 15C6 19 12 19 12 15Q12 13 9 10Z")
        accent("M17 2Q17 4 20 4Q17 4 17 6Q17 4 14 4Q17 4 17 2Z")
    }
    glyph("yard") {
        line("M10 12Q8 3 13 3Q18 3 17 12M18 10C24 10 24 18 18 18")
        shape("M9 15L5 8L2 10L9 20Z")
        solid("M8 9H18V19Q18 21 16 21H10Q8 21 8 19Z")
        shine("M11 12V17")
        line("M2 10L6 7")
    }
    glyph("set_meal") {
        solid("M8 12C11 4 19 5 22 12C19 19 11 20 8 12L2 17V7Z")
        line("M16 7Q13 12 16 17M18.5 11V11.1")
        accent("M9 3Q9 6 12 6Q9 6 9 9Q9 6 6 6Q9 6 9 3Z")
    }
    glyph("shopping_basket") {
        solid("M3 10H21L19 19Q18 21 16 21H8Q6 21 5 19Z")
        shape("M2 8H22V12H2Z")
        line("M7 9L10 3M17 9L14 3")
        shine("M8 15L8.5 18M12 15V18M16 15L15.5 18")
    }
    glyph("baby_rattle") {
        shape("M12 16L7 21C4 24 0 20 3 17L8 12Z")
        solid("M14 2C24.7 2 24.7 18 14 18C3.3 18 3.3 2 14 2Z")
        shape("M6 9L15 18Q18 18 20 15L9 4Q6 6 6 9Z")
        shine("M15 5L18 7")
    }
    glyph("bathtub") {
        line("M4 13V6C4 2 10 2 10 6V7M6 21L8 18M18 21L16 18")
        solid("M3 12H21Q21 19 16 19H8Q3 19 3 12Z")
        shape("M2 10H22V13H2Z")
        accent("M16 5C16 1 22 1 22 5C22 9 16 9 16 5ZM12 8C12 5 16 5 16 8C16 10 12 10 12 8Z")
    }
    glyph("ac_unit") {
        shape("M5 4H19Q22 4 22 7V11Q22 14 19 14H5Q2 14 2 11V7Q2 4 5 4Z")
        solid("M5 14V10H19V14Z")
        line("M16 7H18M7 17L5 20M12 17V21M17 17L19 20")
    }
    glyph("propane_tank") {
        solid("M11 2C21 8 22 15 18 19C13 25 3 21 4 13Q4 10 8 7L9 11Q13 8 11 2Z")
        accent("M13 11C12 14 7 16 10 20Q12 22 15 20C18 17 15 13 13 11Z")
        white("M13 16Q10 19 12 20Q15 20 13 16Z")
    }
    glyph("local_florist") {
        solid("M12 12Q11 3 21 3Q21 13 12 12ZM12 12Q12 4 3 5Q3 13 12 12Z")
        line("M12 15V12L16 8M12 12L8 9")
        shape("M5 14H19L17 21H7Z")
        line("M5 17H19")
    }

    // 数码通信
    glyph("smartphone_dev") {
        solid("M8 2H16Q19 2 19 5V19Q19 22 16 22H8Q5 22 5 19V5Q5 2 8 2Z")
        line("M10 4H14")
        shine("M8 10L10 8M9 14L15 8M10 19H14")
    }
    glyph("phone_android") {
        solid("M4 3L8 2L11 8L8 11Q10 15 14 16L17 13L22 16L21 20Q20 23 14 21C7 19 3 12 2 7Q2 4 4 3Z")
        line("M15 3Q21 3 21 9M15 7Q17 7 17 9")
    }
    glyph("appliance_washer") {
        shape("M6 2H18Q20 2 20 4V20Q20 22 18 22H6Q4 22 4 20V4Q4 2 6 2Z")
        line("M4 7H20M8 4.5H10M16.5 4.5H16.6")
        solid("M12 9C19 9 19 19.5 12 19.5C5 19.5 5 9 12 9Z")
        shine("M9.5 14Q10 12 12 12")
    }
    glyph("server_rack") {
        solid("M5 3H19Q22 3 22 6V9Q22 12 19 12H5Q2 12 2 9V6Q2 3 5 3Z")
        shape("M5 12H19Q22 12 22 15V18Q22 21 19 21H5Q2 21 2 18V15Q2 12 5 12Z")
        line("M6 16.5H11M17.5 16.5H17.6")
        shine("M6 7.5H11M17.5 7.5H17.6")
    }
    glyph("virtual_recharge") {
        shape("M12 2L21 7V17L12 22L3 17V7Z")
        solid("M13 5L7 13H11L10 19L17 11H13Z")
    }
    glyph("camera_alt") {
        solid("M4 7H8L10 4H15L17 7H20Q22 7 22 9V18Q22 20 20 20H4Q2 20 2 18V9Q2 7 4 7Z")
        shape("M12 8.5C18.6 8.5 18.6 18.5 12 18.5C5.4 18.5 5.4 8.5 12 8.5Z")
        fill("M12 11C15.3 11 15.3 16 12 16C8.7 16 8.7 11 12 11Z")
        shine("M5 10H5.5")
    }
    glyph("tablet_mac") {
        shape("M5 4H19Q22 4 22 7V17Q22 20 19 20H5Q2 20 2 17V7Q2 4 5 4Z")
        solid("M5 7H17V17H5Z")
        line("M19.5 11.5V12.5")
        shine("M8 13L11 10")
    }
    glyph("keyboard") {
        line("M12 8Q11 4 16 4H18")
        solid("M4 7H20Q22 7 22 9V18Q22 20 20 20H4Q2 20 2 18V9Q2 7 4 7Z")
        shine("M6 10H7M11 10H12M16 10H17M6 13.5H7M11 13.5H12M16 13.5H17M8 17H16")
    }
    glyph("router") {
        shape("M5 6H19Q22 6 22 9V17Q22 20 19 20H5Q2 20 2 17V9Q2 6 5 6Z")
        solid("M6 11H9V9H15V11H18V17H6Z")
        shine("M9 14V15M12 14V15M15 14V15")
        line("M6 6V3M18 6V3")
    }
    glyph("sim_card") {
        solid("M6 2H13L20 9V20Q20 22 18 22H6Q4 22 4 20V4Q4 2 6 2Z")
        shape("M9 9H15Q17 9 17 11V17Q17 19 15 19H9Q7 19 7 17V11Q7 9 9 9Z")
        line("M12 9V19M7 14H12M12 12H17M12 16H17")
    }
    glyph("speaker") {
        solid("M8 2H16Q19 2 19 5V19Q19 22 16 22H8Q5 22 5 19V5Q5 2 8 2Z")
        shape("M12 10C18 10 18 19 12 19C6 19 6 10 12 10Z")
        ink("M12 5C14 5 14 8 12 8C10 8 10 5 12 5ZM12 13C14 13 14 16 12 16C10 16 10 13 12 13Z")
    }
    glyph("print") {
        shape("M6 3H18V10H6Z")
        solid("M5 8H19Q22 8 22 11V17H2V11Q2 8 5 8Z")
        shine("M17 11H18")
        shape("M6 14H18V21H6Z")
        line("M9 17.5H15")
    }
}
