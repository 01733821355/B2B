package com.example.bdbusiness.data

/**
 * Verified Bangladesh corporate, bank, MFS, hotel, resort, restaurant,
 * shopping mall, chain shop, electronics & airline directory.
 * SEED_VERSION = 3 merges all new entries & backfills Offer World metadata safely.
 */
object BdSeedData {
  const val SEED_VERSION = 3

  private fun biz(
    id: String,
    name: String,
    address: String,
    category: String,
    industry: String,
    type: String,
    website: String,
    lat: Double,
    lng: Double,
    division: String = "Dhaka",
    district: String = "Dhaka",
    upazila: String = "Gulshan",
    area: String = "",
    postcode: String = "",
    phone: String = "",
    fb: String = "",
    dealerStatus: String = "",
    entityStatus: String = "Corporate",
    ts: Long
  ) = BdBusiness(
    id = id,
    companyName = name,
    fullAddress = address,
    division = division,
    district = district,
    upazila = upazila,
    area = area,
    postcode = postcode,
    businessCategory = category,
    industry = industry,
    businessType = type,
    dealerDistributorStatus = dealerStatus,
    entityStatus = entityStatus,
    phoneNumber = phone,
    website = website,
    facebookPage = fb,
    googleMapsUrl = "https://maps.google.com/?q=$lat,$lng",
    latitude = lat,
    longitude = lng,
    sourceLink = website,
    lastVerifiedDate = "2026-12-28",
    verificationStatus = "VERIFIED",
    createdBy = "public_directory",
    createdAtMs = ts,
    updatedAtMs = ts
  )

  fun initialBusinesses(nowMs: Long): List<BdBusiness> {
    var i = 0L
    fun t(): Long = nowMs - (i++ * 1000L)

    return listOf(
      // --- BANKS (22) ---
      biz("bd_biz_ebl", "Eastern Bank PLC (EBL)", "100 Gulshan Avenue, Dhaka-1212", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.ebl.com.bd", 23.7937, 90.4143, area = "Gulshan-2", postcode = "1212", phone = "16230", ts = t()),
      biz("bd_biz_citybank", "The City Bank PLC", "Jibon Bima Tower, 10 Dilkusha C/A, Motijheel, Dhaka-1000", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.citybankplc.com", 23.7272, 90.4177, upazila = "Motijheel", area = "Dilkusha", postcode = "1000", ts = t()),
      biz("bd_biz_bracbank", "BRAC Bank PLC", "Anik Tower, 220/B Tejgaon-Gulshan Link Rd, Dhaka-1208", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.bracbank.com", 23.7706, 90.4090, upazila = "Tejgaon", area = "Tejgaon", postcode = "1208", ts = t()),
      biz("bd_biz_dbbl", "Dutch-Bangla Bank PLC (DBBL)", "47 Motijheel Commercial Area, Dhaka-1000", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.dutchbanglabank.com", 23.7294, 90.4184, upazila = "Motijheel", area = "Motijheel C/A", postcode = "1000", ts = t()),
      biz("bd_biz_primebank", "Prime Bank PLC", "Adamjee Court Annex Building-2, 119-120 Motijheel C/A, Dhaka-1000", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.primebank.com.bd", 23.7285, 90.4179, upazila = "Motijheel", area = "Motijheel", postcode = "1000", ts = t()),
      biz("bd_biz_mtb", "Mutual Trust Bank PLC (MTB)", "MTB Centre, 26 Gulshan Avenue, Dhaka-1212", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.mutualtrustbank.com", 23.7813, 90.4158, area = "Gulshan-1", postcode = "1212", ts = t()),
      biz("bd_biz_ucb", "United Commercial Bank PLC (UCB)", "Plot CWS-(A)-1, Road 34, Gulshan Avenue, Dhaka-1212", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.ucb.com.bd", 23.7889, 90.4148, area = "Gulshan-2", postcode = "1212", ts = t()),
      biz("bd_biz_scb", "Standard Chartered Bank BD", "67 Gulshan Avenue, Dhaka-1212", "Corporate", "Banking & Finance", "International Bank", "https://www.sc.com/bd", 23.7867, 90.4163, area = "Gulshan-1", postcode = "1212", ts = t()),
      biz("bd_biz_bankasia", "Bank Asia PLC", "Bank Asia Tower, 32-34 Kazi Nazrul Islam Ave, Karwan Bazar, Dhaka-1215", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.bankasia-bd.com", 23.7512, 90.3927, upazila = "Tejgaon", area = "Karwan Bazar", postcode = "1215", ts = t()),
      biz("bd_biz_southeast", "Southeast Bank PLC", "Eunoos Trade Centre, 52-53 Dilkusha C/A, Dhaka-1000", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.southeastbank.com", 23.7263, 90.4188, upazila = "Motijheel", area = "Dilkusha", postcode = "1000", ts = t()),
      biz("bd_biz_dhakabank", "Dhaka Bank PLC", "Plot CWS(C)-10, Bir Uttam AK Khandakar Rd, Gulshan-1, Dhaka-1212", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.dhakabank.com.bd", 23.7804, 90.4168, area = "Gulshan-1", postcode = "1212", ts = t()),
      biz("bd_biz_pubali", "Pubali Bank PLC", "26 Dilkusha Commercial Area, Dhaka-1000", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.pubalibangla.com", 23.7281, 90.4170, upazila = "Motijheel", area = "Dilkusha", postcode = "1000", ts = t()),
      biz("bd_biz_ibbl", "Islami Bank Bangladesh PLC", "Islami Bank Tower, 40 Dilkusha C/A, Dhaka-1000", "Corporate", "Banking & Finance", "Islamic Bank", "https://www.islamibankbd.com", 23.7279, 90.4181, upazila = "Motijheel", area = "Dilkusha", postcode = "1000", ts = t()),
      biz("bd_biz_jamuna", "Jamuna Bank PLC", "Jamuna Bank Tower, Plot 14, Gulshan-1, Dhaka-1212", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://jamunabankbd.com", 23.7794, 90.4173, area = "Gulshan-1", postcode = "1212", ts = t()),
      biz("bd_biz_trust", "Trust Bank PLC", "Shadhinata Tower, Bir Sreshtha Shaheed Jahangir Gate, Dhaka-1206", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.tblbd.com", 23.7852, 90.3982, upazila = "Cantonment", area = "Cantonment", postcode = "1206", ts = t()),
      biz("bd_biz_hsbc", "HSBC Bangladesh", "Shanta Western Tower, 186 Bir Uttam Mir Shawkat Sarak, Tejgaon, Dhaka-1208", "Corporate", "Banking & Finance", "International Bank", "https://www.hsbc.com.bd", 23.7671, 90.4048, upazila = "Tejgaon", area = "Tejgaon I/A", postcode = "1208", ts = t()),
      biz("bd_biz_ncc", "NCC Bank PLC", "NCC Bank Bhaban, 13/1-13/2 Toyenbee Circular Rd, Motijheel, Dhaka-1000", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.nccbank.com.bd", 23.7305, 90.4192, upazila = "Motijheel", area = "Motijheel", postcode = "1000", ts = t()),
      biz("bd_biz_abbank", "AB Bank PLC", "The Skymark, 18 Gulshan Avenue, Gulshan-1, Dhaka-1212", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://abbl.com", 23.7791, 90.4162, area = "Gulshan-1", postcode = "1212", ts = t()),
      biz("bd_biz_onebank", "ONE Bank PLC", "HRC Bhaban, 46 Karwan Bazar C/A, Dhaka-1215", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.onebank.com.bd", 23.7519, 90.3935, upazila = "Tejgaon", area = "Karwan Bazar", postcode = "1215", ts = t()),
      biz("bd_biz_premier", "The Premier Bank PLC", "Iqbal Centre, 42 Kemal Ataturk Avenue, Banani, Dhaka-1213", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://thepremierbankplc.com", 23.7939, 90.4042, area = "Banani", postcode = "1213", ts = t()),
      biz("bd_biz_mbl", "Mercantile Bank PLC", "61 Dilkusha Commercial Area, Dhaka-1000", "Corporate", "Banking & Finance", "Private Commercial Bank", "https://www.mblbd.com", 23.7269, 90.4189, upazila = "Motijheel", area = "Dilkusha", postcode = "1000", ts = t()),
      biz("bd_biz_sjibl", "Shahjalal Islami Bank PLC", "Plot 4, Block CWN(C), Gulshan Avenue, Gulshan-2, Dhaka-1212", "Corporate", "Banking & Finance", "Islamic Bank", "https://sjiblbd.com", 23.7931, 90.4150, area = "Gulshan-2", postcode = "1212", ts = t()),

      // --- MFS / DIGITAL PAYMENTS (3) ---
      biz("bd_biz_bkash", "bKash Limited", "Shadhinata Tower, 1 Bir Sreshtha Shaheed Jahangir Gate, Dhaka-1206", "Service Provider", "MFS / FinTech", "Mobile Financial Service", "https://www.bkash.com", 23.7848, 90.3987, upazila = "Cantonment", area = "Dhaka Cantonment", postcode = "1206", phone = "16247", ts = t()),
      biz("bd_biz_nagad", "Nagad Limited", "Delta Dahlia Tower, 36 Kemal Ataturk Avenue, Banani, Dhaka-1213", "Service Provider", "MFS / FinTech", "Mobile Financial Service", "https://www.nagad.com.bd", 23.7934, 90.4039, area = "Banani", postcode = "1213", phone = "16167", ts = t()),
      biz("bd_biz_upay", "Upay (UCB Fintech)", "Plot CWS-(A)-1, Road 34, Gulshan Avenue, Dhaka-1212", "Service Provider", "MFS / FinTech", "Mobile Financial Service", "https://www.upaybd.com", 23.7891, 90.4149, area = "Gulshan-2", postcode = "1212", phone = "16268", ts = t()),

      // --- HOTELS, RESORTS & MOTELS (15) ---
      biz("bd_biz_intercon", "InterContinental Dhaka", "1 Minto Road, GPO Box 504, Dhaka-1000", "Service Provider", "Hospitality & Hotels", "5-Star Hotel", "https://intercontinentaldhaka.com", 23.7414, 90.3963, upazila = "Ramna", area = "Shahbagh / Minto Rd", postcode = "1000", ts = t()),
      biz("bd_biz_westin", "The Westin Dhaka", "Main Gulshan Avenue, Plot 01, Road 45, Gulshan-2, Dhaka-1212", "Service Provider", "Hospitality & Hotels", "5-Star Hotel", "https://www.marriott.com", 23.7930, 90.4146, area = "Gulshan-2", postcode = "1212", ts = t()),
      biz("bd_biz_sonargaon", "Pan Pacific Sonargaon Dhaka", "107 Kazi Nazrul Islam Avenue, Karwan Bazar, Dhaka-1215", "Service Provider", "Hospitality & Hotels", "5-Star Hotel", "https://www.panpacific.com", 23.7495, 90.3941, upazila = "Tejgaon", area = "Karwan Bazar", postcode = "1215", ts = t()),
      biz("bd_biz_radisson", "Radisson Blu Dhaka Water Garden", "Airport Road, Dhaka Cantonment, Dhaka-1206", "Service Provider", "Hospitality & Hotels", "5-Star Hotel", "https://www.radissonhotels.com", 23.8162, 90.4091, upazila = "Cantonment", area = "Airport Road", postcode = "1206", ts = t()),
      biz("bd_biz_lemeridien", "Le Méridien Dhaka", "79/A Commercial Area, Airport Road, Nikunja 2, Khilkhet, Dhaka-1229", "Service Provider", "Hospitality & Hotels", "5-Star Hotel", "https://www.marriott.com", 23.8364, 90.4171, upazila = "Khilkhet", area = "Nikunja-2", postcode = "1229", ts = t()),
      biz("bd_biz_renaissance", "Renaissance Dhaka Gulshan Hotel", "78 Gulshan Avenue, Dhaka-1212", "Service Provider", "Hospitality & Hotels", "5-Star Hotel", "https://www.marriott.com/hotels/travel/dacbr-renaissance-dhaka-gulshan-hotel/", 23.7885, 90.4161, area = "Gulshan-1", postcode = "1212", ts = t()),
      biz("bd_biz_crowne", "Crowne Plaza Dhaka Gulshan", "6/A North Avenue, Commercial Plot 47, Gulshan-2, Dhaka-1212", "Service Provider", "Hospitality & Hotels", "5-Star Hotel", "https://www.ihg.com/crowneplaza/hotels/us/en/dhaka/dacgl/hoteldetail", 23.7949, 90.4143, area = "Gulshan-2", postcode = "1212", ts = t()),
      biz("bd_biz_seapearl", "Sea Pearl Beach Resort & Spa", "Jaliapalong, Inani Beach, Ukhia, Cox's Bazar-4750", "Service Provider", "Resorts & Tourism", "5-Star Beach Resort", "https://seapearlcoxsbazar.com", 21.2194, 92.0462, division = "Chattogram", district = "Cox's Bazar", upazila = "Ukhia", area = "Inani Beach", postcode = "4750", ts = t()),
      biz("bd_biz_sayeman", "Sayeman Beach Resort", "Marine Drive, Kolatoli, Cox's Bazar-4700", "Service Provider", "Resorts & Tourism", "Beach Resort", "https://sayemanresort.com", 21.4169, 91.9814, division = "Chattogram", district = "Cox's Bazar", upazila = "Cox's Bazar Sadar", area = "Kolatoli", postcode = "4700", ts = t()),
      biz("bd_biz_longbeach", "Long Beach Hotel Cox's Bazar", "14 Kalatoli Hotel-Motel Zone, Cox's Bazar-4700", "Service Provider", "Resorts & Tourism", "Beach Hotel", "https://longbeachhotelbd.com", 21.4222, 91.9829, division = "Chattogram", district = "Cox's Bazar", upazila = "Cox's Bazar Sadar", area = "Kolatoli", postcode = "4700", ts = t()),
      biz("bd_biz_grandsultan", "Grand Sultan Tea Resort & Golf", "Radhanagar, Sreemangal, Moulvibazar-3210", "Service Provider", "Resorts & Tourism", "5-Star Resort", "https://www.grandsultanresort.com", 24.3037, 91.7712, division = "Sylhet", district = "Moulvibazar", upazila = "Sreemangal", area = "Radhanagar", postcode = "3210", ts = t()),
      biz("bd_biz_dusai", "DuSai Resort & Spa", "Niteshwar, Giashnagar, Moulvibazar-3200", "Service Provider", "Resorts & Tourism", "Boutique Villa Resort", "https://www.dusairesorts.com", 24.4422, 91.7972, division = "Sylhet", district = "Moulvibazar", upazila = "Moulvibazar Sadar", area = "Giashnagar", postcode = "3200", ts = t()),
      biz("bd_biz_agrabad", "Hotel Agrabad", "1676 Sabder Ali Road, Agrabad C/A, Chattogram-4100", "Service Provider", "Hospitality & Hotels", "Hotel", "http://agrabadhotel.com", 22.3236, 91.8123, division = "Chattogram", district = "Chattogram", upazila = "Double Mooring", area = "Agrabad C/A", postcode = "4100", ts = t()),
      biz("bd_biz_peninsula", "The Peninsula Chittagong", "Bulbul Center, 486/B O.R. Nizam Road, CDA Ave, Chattogram-4100", "Service Provider", "Hospitality & Hotels", "Hotel", "https://www.peninsulactg.com", 22.3563, 91.8211, division = "Chattogram", district = "Chattogram", upazila = "Panchlaish", area = "GEC Circle", postcode = "4100", ts = t()),
      biz("bd_biz_parjatan", "Bangladesh Parjatan Corporation (Govt. Motels)", "Parjatan Bhaban, E-5 C/1 Agargaon, Sher-e-Bangla Nagar, Dhaka-1207", "Service Provider", "Hotels & Motels", "Govt. Motel Network", "https://hotels.gov.bd", 23.7764, 90.3766, upazila = "Mohammadpur", area = "Agargaon", postcode = "1207", ts = t()),

      // --- RESTAURANTS & CHAINS (8) ---
      biz("bd_biz_kfc", "KFC Bangladesh", "Dhaka & Nationwide Outlets (Transcom Foods)", "Retailer", "Food & Restaurants", "QSR Chain", "https://kfc.com.bd", 23.7945, 90.4128, area = "Gulshan-2", fb = "https://www.facebook.com/KFCPadma", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_pizzahut", "Pizza Hut Bangladesh", "Dhaka & Nationwide Outlets (Transcom Foods)", "Retailer", "Food & Restaurants", "Restaurant Chain", "https://pizzahutbd.com", 23.7941, 90.4125, area = "Gulshan-2", fb = "https://www.facebook.com/pizzahutbd", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_dominos", "Domino's Pizza Bangladesh", "Dhanmondi / Nationwide Outlets, Dhaka", "Retailer", "Food & Restaurants", "Restaurant Chain", "https://dominos.com.bd", 23.7458, 90.3742, upazila = "Dhanmondi", area = "Dhanmondi", fb = "https://www.facebook.com/DominosPizzaBangladesh", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_burgerking", "Burger King Bangladesh", "Banani / Nationwide Outlets, Dhaka", "Retailer", "Food & Restaurants", "QSR Chain", "https://burgerking.com.bd", 23.7936, 90.4063, area = "Banani", fb = "https://www.facebook.com/BurgerKingBD", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_sultansdine", "Sultan's Dine", "Dhanmondi / Nationwide Branches, Dhaka", "Retailer", "Food & Restaurants", "Restaurant Chain", "https://sultansdinebd.com", 23.7462, 90.3755, upazila = "Dhanmondi", area = "Dhanmondi", fb = "https://www.facebook.com/sultansdinebd", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_kacchibhai", "Kacchi Bhai", "Dhaka & Nationwide Branches", "Retailer", "Food & Restaurants", "Restaurant Chain", "https://kacchibhai.com", 23.7510, 90.3788, upazila = "Dhanmondi", area = "Dhanmondi", fb = "https://www.facebook.com/kacchibhaibd", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_chillox", "Chillox", "Banani / Nationwide Outlets, Dhaka", "Retailer", "Food & Restaurants", "Burger Chain", "https://www.facebook.com/chilloxbd", 23.7932, 90.4055, area = "Banani", fb = "https://www.facebook.com/chilloxbd", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_takeout", "Takeout", "Banani / Nationwide Outlets, Dhaka", "Retailer", "Food & Restaurants", "Burger Chain", "https://bdtakeout.com", 23.7940, 90.4048, area = "Banani", fb = "https://www.facebook.com/bdtakeout", entityStatus = "Retailer", ts = t()),

      // --- SHOPPING MALLS (4) ---
      biz("bd_biz_jfp", "Jamuna Future Park", "KA-244 Kuril, Pragati Sarani, Dhaka-1229", "Retailer", "Shopping Mall", "Mega Shopping Mall", "https://jamunafuturepark.com", 23.8135, 90.4243, upazila = "Badda", area = "Kuril", postcode = "1229", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_bcity", "Bashundhara City Shopping Complex", "Panthapath, Karwan Bazar, Dhaka-1215", "Retailer", "Shopping Mall", "Shopping Mall", "https://www.bashundharacity2.com", 23.7510, 90.3905, upazila = "Tejgaon", area = "Panthapath", postcode = "1215", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_policeplaza", "Police Plaza Concord", "Plot 02, Road 144, Gulshan-1, Dhaka-1212", "Retailer", "Shopping Mall", "Shopping Mall", "https://policeplazaconcord.com", 23.7736, 90.4171, area = "Gulshan-1", postcode = "1212", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_sanmar", "Sanmar Ocean City", "997 CDA Avenue, East Nasirabad, GEC, Chattogram-4000", "Retailer", "Shopping Mall", "Shopping Mall", "https://www.mysanmar.com", 22.3578, 91.8214, division = "Chattogram", district = "Chattogram", upazila = "Panchlaish", area = "GEC Circle", postcode = "4000", entityStatus = "Retailer", ts = t()),

      // --- CHAIN SHOPS, FASHION, SUPERSTORES & ELECTRONICS (20) ---
      biz("bd_biz_aarong", "Aarong", "Tejgaon, Dhaka-1208 (Nationwide Outlets)", "Retailer", "Fashion & Lifestyle", "Retail Chain", "https://www.aarong.com", 23.7644, 90.4063, upazila = "Tejgaon", area = "Tejgaon", postcode = "1208", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_apex", "Apex Footwear Limited", "House 6, Road 137, Block SE(D), Gulshan-1, Dhaka-1212", "Retailer", "Footwear & Leather", "Retail Chain & Exporter", "https://www.apex4u.com", 23.7797, 90.4184, area = "Gulshan-1", postcode = "1212", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_bata", "Bata Shoe Company (Bangladesh) Ltd.", "Tongi Industrial Area, Gazipur (Nationwide Outlets)", "Retailer", "Footwear & Retail", "Retail Chain", "https://www.batabd.com", 23.8980, 90.4044, district = "Gazipur", upazila = "Tongi", area = "Tongi I/A", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_yellow", "Yellow (Beximco)", "Dhaka & Nationwide Outlets", "Retailer", "Fashion & Apparel", "Retail Chain", "https://www.yellowclothing.net", 23.7931, 90.4050, area = "Banani", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_lereve", "Le Reve", "Dhaka & Nationwide Outlets", "Retailer", "Fashion & Apparel", "Retail Chain", "https://www.lerevecraze.com", 23.7631, 90.4220, upazila = "Badda", area = "Banasree", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_ecstasy", "Ecstasy", "Dhaka & Nationwide Outlets", "Retailer", "Fashion & Lifestyle", "Retail Chain", "https://ecstasybd.com", 23.7918, 90.4141, area = "Gulshan-1", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_shwapno", "Shwapno (ACI Logistics)", "Dhaka & Nationwide Superstore Chain", "Retailer", "Supermarket & Grocery", "Superstore Chain", "https://www.shwapno.com", 23.7676, 90.4027, upazila = "Tejgaon", area = "Tejgaon I/A", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_meenabazar", "Meena Bazar", "House 44, Road 16 (Old 27), Dhanmondi, Dhaka-1209", "Retailer", "Supermarket & Grocery", "Superstore Chain", "https://meenabazaronline.com", 23.7568, 90.3765, upazila = "Dhanmondi", area = "Dhanmondi", postcode = "1209", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_unimart", "Unimart", "Plot 90, Road 11A, Gulshan-2, Dhaka-1212", "Retailer", "Supermarket & Grocery", "Superstore Chain", "https://unimart.online", 23.7905, 90.4167, area = "Gulshan-2", postcode = "1212", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_agora", "Agora", "Dhaka & Nationwide Superstores", "Retailer", "Supermarket & Grocery", "Superstore Chain", "https://agorabd.com", 23.7525, 90.3771, upazila = "Dhanmondi", area = "Rifles Square", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_chaldal", "Chaldal Limited", "House 47, Road 1/A, Niketan, Gulshan-1, Dhaka-1212", "Retailer", "E-Commerce Grocery", "Online Grocery", "https://chaldal.com", 23.7753, 90.4112, area = "Niketan", postcode = "1212", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_daraz", "Daraz Bangladesh", "Asfia Tower, House 76, Road 11, Banani, Dhaka-1213", "Retailer", "E-Commerce", "Marketplace", "https://www.daraz.com.bd", 23.7907, 90.4066, area = "Banani", postcode = "1213", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_pickaboo", "Pickaboo", "Banani, Dhaka-1213", "Retailer", "E-Commerce Electronics", "Tech Store", "https://pickaboo.com", 23.7916, 90.4071, area = "Banani", postcode = "1213", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_foodpanda", "Foodpanda Bangladesh", "Banani, Dhaka-1213", "Service Provider", "Food Delivery", "Delivery Platform", "https://www.foodpanda.com.bd", 23.7938, 90.4075, area = "Banani", postcode = "1213", ts = t()),
      biz("bd_biz_pathao", "Pathao Limited", "Banani, Dhaka-1213", "Service Provider", "Tech & Delivery", "Super App", "https://pathao.com", 23.7924, 90.4059, area = "Banani", postcode = "1213", ts = t()),
      biz("bd_biz_singer", "Singer Bangladesh Ltd.", "5B, Road 126, Gulshan-1, Dhaka-1212", "Dealer", "Electronics & Appliances", "Retailer & Dealer", "https://singerbd.com", 23.7809, 90.4176, area = "Gulshan-1", postcode = "1212", dealerStatus = "Dealer", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_transcom_dig", "Transcom Digital", "Gulshan North C/A, Dhaka-1212", "Dealer", "Electronics & Appliances", "Authorized Dealer", "https://www.transcomdigital.com", 23.7946, 90.4129, area = "Gulshan-2", postcode = "1212", dealerStatus = "Authorized Dealer", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_rangs", "Rangs Electronics / eMART", "Dhaka & Nationwide Showrooms", "Dealer", "Electronics & Appliances", "Authorized Dealer", "https://rangsemart.com.bd", 23.7574, 90.3910, upazila = "Tejgaon", area = "Farmgate", dealerStatus = "Authorized Dealer", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_startech", "Star Tech Ltd.", "Dhaka & Nationwide Branches", "Dealer", "Computers & Electronics", "Retailer & Dealer", "https://www.startech.com.bd", 23.7508, 90.3913, upazila = "Motijheel", area = "Dhaka", dealerStatus = "Authorized Dealer", entityStatus = "Retailer", ts = t()),
      biz("bd_biz_ryans", "Ryans Computers Ltd.", "Dhaka & Nationwide IT Retail Chain", "Dealer", "IT & Electronics", "Retailer & Dealer", "https://www.ryans.com", 23.7516, 90.3932, upazila = "Motijheel", area = "Dhaka", dealerStatus = "Authorized Dealer", entityStatus = "Retailer", ts = t()),

      // --- AVIATION & TRAVEL (6) ---
      biz("bd_biz_biman", "Biman Bangladesh Airlines", "Balaka, Kurmitola, Dhaka-1229", "Service Provider", "Aviation & Travel", "National Flag Carrier", "https://www.biman-airlines.com", 23.8433, 90.3978, upazila = "Uttara", area = "Kurmitola", postcode = "1229", ts = t()),
      biz("bd_biz_usbangla", "US-Bangla Airlines", "77 Sohrawardi Avenue, Baridhara, Dhaka-1212", "Service Provider", "Aviation & Travel", "Commercial Airline", "https://www.usbangla-airlines.com", 23.8002, 90.4219, area = "Baridhara", postcode = "1212", ts = t()),
      biz("bd_biz_novoair", "NOVOAIR", "House 50, Road 11, Block F, Banani, Dhaka-1213", "Service Provider", "Aviation & Travel", "Commercial Airline", "https://www.flynovoair.com", 23.7903, 90.4084, area = "Banani", postcode = "1213", ts = t()),
      biz("bd_biz_airastra", "Air Astra", "Siaam Tower, Plot 15, Sector 3, Uttara, Dhaka-1230", "Service Provider", "Aviation & Travel", "Commercial Airline", "https://airastra.com", 23.8622, 90.3975, upazila = "Uttara", area = "Uttara", postcode = "1230", ts = t()),
      biz("bd_biz_gozayaan", "GoZayaan", "Gulshan, Dhaka-1212", "Service Provider", "Travel & Booking", "Online Travel Agency", "https://gozayaan.com", 23.7880, 90.4150, area = "Gulshan-1", postcode = "1212", ts = t()),
      biz("bd_biz_sharetrip", "ShareTrip", "House 1, Road 17, Block C, Banani, Dhaka-1213", "Service Provider", "Travel & Booking", "Online Travel Agency", "https://sharetrip.net", 23.7933, 90.4044, area = "Banani", postcode = "1213", ts = t()),

      // --- MAJOR CORPORATE / MANUFACTURERS / TELECOMS (14) ---
      biz("bd_biz_walton", "Walton Hi-Tech Industries PLC", "Plot-1088, Block-I, Bashundhara R/A, Dhaka-1229", "Manufacturer", "Electronics & Appliances", "Manufacturer & Dealer Network", "https://www.waltonbd.com", 23.8135, 90.4257, upazila = "Badda", area = "Bashundhara R/A", postcode = "1229", dealerStatus = "Dealer & Distributor", entityStatus = "Manufacturer", ts = t()),
      biz("bd_biz_walton_hq", "Walton Industrial HQ (Gazipur)", "Chandra, Kaliakoir, Gazipur", "Manufacturer", "Electronics & Manufacturing", "Factory & HQ", "https://www.waltonbd.com", 24.0411, 90.2447, district = "Gazipur", upazila = "Kaliakair", area = "Chandra", postcode = "1750", dealerStatus = "Distributor", entityStatus = "Manufacturer", ts = t()),
      biz("bd_biz_pranrfl", "PRAN-RFL Group", "PRAN-RFL Center, 105 Pragati Sarani, Middle Badda, Dhaka-1212", "Manufacturer", "FMCG & Consumer Goods", "Conglomerate & Distributor", "https://www.rflbd.com", 23.7805, 90.4256, upazila = "Badda", area = "Middle Badda", postcode = "1212", dealerStatus = "Distributor", entityStatus = "Manufacturer", ts = t()),
      biz("bd_biz_aci", "ACI PLC", "ACI Centre, 245 Tejgaon I/A, Dhaka-1208", "Manufacturer", "Pharma & Consumer Goods", "Public Listed Conglomerate", "https://www.aci-bd.com", 23.7676, 90.4027, upazila = "Tejgaon", area = "Tejgaon I/A", postcode = "1208", dealerStatus = "Distributor", ts = t()),
      biz("bd_biz_gp", "Grameenphone Ltd.", "GP House, Bashundhara, Baridhara, Dhaka-1229", "Corporate", "Telecommunications", "Mobile Network Operator", "https://www.grameenphone.com", 23.8124, 90.4274, upazila = "Badda", area = "Bashundhara", postcode = "1229", ts = t()),
      biz("bd_biz_robi", "Robi Axiata PLC", "The Forum, 187-188/B Tejgaon I/A, Dhaka-1208", "Corporate", "Telecommunications", "Mobile Network Operator", "https://www.robi.com.bd", 23.7689, 90.4050, upazila = "Tejgaon", area = "Tejgaon I/A", postcode = "1208", ts = t()),
      biz("bd_biz_square", "Square Pharmaceuticals PLC", "Square Centre, 48 Mohakhali C/A, Dhaka-1212", "Manufacturer", "Pharmaceuticals", "Public Listed Company", "https://www.squarepharma.com.bd", 23.7783, 90.4006, area = "Mohakhali", postcode = "1212", entityStatus = "Manufacturer", ts = t()),
      biz("bd_biz_beximco", "Beximco Pharmaceuticals PLC", "19 Dhanmondi R/A, Road 7, Dhaka-1205", "Manufacturer", "Pharmaceuticals", "Public Listed Company", "https://www.beximcopharma.com", 23.7465, 90.3760, upazila = "Dhanmondi", area = "Dhanmondi", postcode = "1205", entityStatus = "Manufacturer", ts = t()),
      biz("bd_biz_bsrm", "BSRM (Steel Re-Rolling Mills)", "Ali Mansion, 1207/1099 Sadarghat Rd, Chattogram-4000", "Manufacturer", "Steel & Construction", "Industrial Manufacturer", "https://bsrm.com", 22.3338, 91.8325, division = "Chattogram", district = "Chattogram", upazila = "Kotwali", area = "Sadarghat", postcode = "4000", entityStatus = "Manufacturer", ts = t()),
      biz("bd_biz_akkhan", "A.K. Khan & Company Ltd.", "Batali Hills, Chattogram-4000", "Distributor", "Conglomerate & Logistics", "Industrial Conglomerate", "https://www.akkhan.com", 22.3458, 91.8172, division = "Chattogram", district = "Chattogram", upazila = "Kotwali", area = "Batali Hills", postcode = "4000", dealerStatus = "Distributor", ts = t()),
      biz("bd_biz_citygroup", "City Group", "City House, Plot NW(J)06, Road 51, Gulshan-2, Dhaka-1212", "Wholesaler", "FMCG & Commodities", "Industrial Conglomerate", "https://www.citygroup.com.bd", 23.7928, 90.4152, area = "Gulshan-2", postcode = "1212", dealerStatus = "Distributor", entityStatus = "Manufacturer", ts = t()),
      biz("bd_biz_mgi", "Meghna Group of Industries (MGI)", "Fresh Villa, House 15, Road 34, Gulshan-1, Dhaka-1212", "Manufacturer", "FMCG & Cement", "Industrial Conglomerate", "https://mgi.org", 23.7809, 90.4161, area = "Gulshan-1", postcode = "1212", dealerStatus = "Distributor", entityStatus = "Manufacturer", ts = t()),
      biz("bd_biz_akij", "Akij Group", "Akij House, 198 Tejgaon I/A, Dhaka-1208", "Manufacturer", "Conglomerate", "Industrial Group", "https://www.akij.net", 23.7679, 90.4055, upazila = "Tejgaon", area = "Tejgaon I/A", postcode = "1208", ts = t()),
      biz("bd_biz_transcom", "Transcom Group", "Gulshan Tower, Plot 31, Road 53, Gulshan North C/A, Dhaka-1212", "Distributor", "Consumer Goods & Pharma", "Distributor & Corporate", "https://www.transcombd.com", 23.7945, 90.4128, area = "Gulshan-2", postcode = "1212", dealerStatus = "Authorized Distributor", ts = t()),
      biz("bd_biz_bashundhara", "Bashundhara Group", "Plot-3, Block-G, Bashundhara R/A, Dhaka-1229", "Corporate", "Real Estate & Cement", "Industrial Conglomerate", "https://www.bashundharagroup.com", 23.8161, 90.4270, upazila = "Badda", area = "Bashundhara R/A", postcode = "1229", ts = t()),
      biz("bd_biz_dbl", "DBL Group", "South Avenue Tower, House 50, Road 3, Gulshan Ave, Dhaka-1212", "Exporter", "RMG & Textiles", "Export-Oriented Group", "https://dbl-group.com", 23.7817, 90.4153, area = "Gulshan-1", postcode = "1212", entityStatus = "Manufacturer", ts = t())
    )
  }

  fun initialOffers(nowMs: Long): List<BdOffer> = BdSeedOffersData.buildAllOffers(nowMs)

  fun initialSources(nowMs: Long): List<BdDataSource> = listOf(
    BdDataSource("src_ebl", "Eastern Bank PLC (EBL)", "MANUAL", "Bank", "https://www.ebl.com.bd", "ENABLED", "2026-12-28", "OK", "", 2, nowMs, nowMs),
    BdDataSource("src_city", "The City Bank PLC", "MANUAL", "Credit Card", "https://www.citybankplc.com/offers-and-rewards", "ENABLED", "2026-12-28", "OK", "", 1, nowMs, nowMs),
    BdDataSource("src_brac", "BRAC Bank PLC", "MANUAL", "Bank", "https://www.bracbank.com/en/offers", "ENABLED", "2026-12-28", "OK", "", 1, nowMs, nowMs),
    BdDataSource("src_bkash", "bKash Campaigns", "MANUAL", "MFS", "https://www.bkash.com/en/campaign", "ENABLED", "2026-12-28", "OK", "", 1, nowMs, nowMs),
    BdDataSource("src_nagad", "Nagad Offers", "MANUAL", "MFS", "https://www.nagad.com.bd/offers", "ENABLED", "2026-12-28", "OK", "", 1, nowMs, nowMs),
    BdDataSource("src_upay", "Upay Offers", "MANUAL", "MFS", "https://www.upaybd.com/offers", "ENABLED", "2026-12-28", "OK", "", 1, nowMs, nowMs),
    BdDataSource("src_parjatan", "Govt. Parjatan Motels", "MANUAL", "Motel & Resort", "https://hotels.gov.bd", "ENABLED", "2026-12-28", "OK", "", 1, nowMs, nowMs),
    BdDataSource("src_biman", "Biman Bangladesh Airlines", "MANUAL", "Airlines", "https://www.biman-airlines.com", "ENABLED", "2026-12-28", "OK", "", 1, nowMs, nowMs),
    BdDataSource("src_usbangla", "US-Bangla Airlines", "MANUAL", "Airlines", "https://www.usbangla-airlines.com", "ENABLED", "2026-12-28", "OK", "", 1, nowMs, nowMs)
  )
}
