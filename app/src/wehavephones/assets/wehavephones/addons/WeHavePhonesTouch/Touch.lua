local _, addon = ...
local enabled = addon.enabled
local frame = CreateFrame("Frame")
local applied, editor, selectedSlot, chatHooked, positioningChat, pager, chatTabsHooked
local category, page, entries = "Spells", 1, {}
local undo
-- Bottom of the player and target frames, kept free of the native toolbar.
local unitBottom = 100
local buttons = {}
local Layout, OpenEditor, RefreshEditor, LayoutWorkspace, QueueWorkspace, QueueHud
-- The action wheel replaces the stock action grid when the app asks for it.
local wheelOn = addon.wheel == true
local DefaultWheelHub, WheelWanted
local ACTION_SCALE = 1.35
-- Taller action grids below this aspect ratio. 16:10 is wide on both sides of the
-- native and Lua boundary, whatever the rounding. Keep in step with MobileTouchLayout.
local COMPACT = 1.59
local WHITE = "Interface\\Buttons\\WHITE8X8"
-- The action wheel: nine slots in two arcs around a hub at the lower right. Four rings use
-- Action Bars 6 to 8 (slots 145 to 180). They go with the character like other slots, but a
-- PC shows them only with those bars turned on, so phone and PC can each keep their own bars.
-- Sizes are fractions of the game's height. Keep in step with MobileTouchLayout.
local WHEEL_FIRST, WHEEL_SLOTS, WHEEL_RINGS = 145, 9, 4
-- Ring 1 follows the stance or form, the bonus bar pages 1 to 4 of Blizzard's main bar. It
-- keeps its own slots for them on Action Bars 3 to 5 (slots 49, 25 and 37 onward), so a PC
-- main bar keeps its own stance pages. Pages 1 to 3 take the first nine slots of one bar each,
-- and page 4 takes the last three of every bar.
local WHEEL_PAGES = "[bonusbar:1] 1; [bonusbar:2] 2; [bonusbar:3] 3; [bonusbar:4] 4; 0"
-- The picker and the wheel's secure snippet both use the first slots 49, 25 and 37 as
-- 48, 24 and 36. Keep them in step. Touch.lua is at Lua's limit of 200 locals.
local WHEEL_ANGLES = {180, 143, 107, 70, 180, 154, 129, 104, 78}
local WHEEL_SLOT, WHEEL_HUB, WHEEL_INNER, WHEEL_OUTER = .10, .107, .21, .32
local WHEEL_REACH = WHEEL_OUTER+WHEEL_SLOT*.7
-- The hub key's offset from the wheel's center: .08 toward 120 degrees, .02 clear of every slot.
local WHEEL_KEY_X, WHEEL_KEY_Y = -.04, .069
local WHEEL_RIGHT, WHEEL_GAP, WHEEL_HUB_X, WHEEL_HUB_Y = .975, .17, .125, .075
-- Forever (WOW_PROJECT_CAMELOT) runs Classic content on the Retail UI: Edit Mode,
-- C_SpellBook, combined bags and the objective tracker, without the old Classic globals.
local retail = WOW_PROJECT_ID == WOW_PROJECT_MAINLINE
    or (WOW_PROJECT_CAMELOT ~= nil and WOW_PROJECT_ID == WOW_PROJECT_CAMELOT)
local function SupportedLayout()
    return retail or WOW_PROJECT_ID == WOW_PROJECT_CLASSIC
        or (WOW_PROJECT_BURNING_CRUSADE_CLASSIC and WOW_PROJECT_ID == WOW_PROJECT_BURNING_CRUSADE_CLASSIC)
        or (WOW_PROJECT_MISTS_CLASSIC and WOW_PROJECT_ID == WOW_PROJECT_MISTS_CLASSIC)
end
local function LastPlayerBag()
    return retail and (Constants.InventoryConstants.NumBagSlots+Constants.InventoryConstants.NumReagentBagSlots) or 4
end

-- Overrides last for this UI session and never overwrite saved bindings.
local bindings = {
    W = "MOVEFORWARD", S = "MOVEBACKWARD", A = "STRAFELEFT", D = "STRAFERIGHT",
    SPACE = "JUMP", TAB = "TARGETNEARESTENEMY", ["SHIFT-TAB"] = "TARGETPREVIOUSENEMY",
    F = "INTERACTTARGET", B = "OPENALLBAGS", M = "TOGGLEWORLDMAP",
    R = "TOGGLEAUTORUN", X = "SITORSTAND",
    F1 = "TARGETSELF", F2 = "TARGETPARTYMEMBER1", F3 = "TARGETPARTYMEMBER2",
    F4 = "TARGETPARTYMEMBER3", F5 = "TARGETPARTYMEMBER4", F6 = "TARGETNEARESTFRIEND",
    F7 = "TOGGLERUN", G = "ASSISTTARGET", F11 = "SITORSTAND",
    -- The touch menu. Modifier chords on function keys stay clear of letters players type.
    ["CTRL-SHIFT-F1"] = "TOGGLECHARACTER0", ["CTRL-SHIFT-F2"] = "TOGGLESPELLBOOK", ["CTRL-SHIFT-F3"] = "TOGGLETALENTS",
    ["CTRL-SHIFT-F4"] = "TOGGLEQUESTLOG", ["CTRL-SHIFT-F5"] = "TOGGLESOCIAL", ["CTRL-SHIFT-F6"] = retail and "TOGGLEPROFESSIONBOOK" or "TOGGLECHARACTER1",
    ["CTRL-SHIFT-F7"] = "TOGGLECHARACTER2", ["CTRL-SHIFT-F8"] = "TOGGLECHARACTER4", ["CTRL-SHIFT-F9"] = "TOGGLEPETBOOK",
    ["CTRL-SHIFT-F10"] = "TOGGLEGAMEMENU", ["CTRL-SHIFT-F11"] = "FOLLOWTARGET", ["CTRL-SHIFT-F12"] = "REPLY",
    ["SHIFT-F7"] = "NAMEPLATES",
    -- Dungeons & Raids. Only the Retail-based clients are checked so far.
    ["CTRL-SHIFT-INSERT"] = retail and "TOGGLEGROUPFINDER" or nil,
    -- Guild & Communities. Checked on Forever.
    ["CTRL-SHIFT-HOME"] = retail and "TOGGLEGUILDTAB" or nil,
    -- Only Forever has Legacies.
    ["CTRL-SHIFT-UP"] = WOW_PROJECT_CAMELOT ~= nil and WOW_PROJECT_ID == WOW_PROJECT_CAMELOT and "TOGGLELEGACYSYSTEM" or nil,
}

local function Notice(text)
    UIErrorsFrame:AddMessage(text, 1, .8, .2)
end

local function CanEdit()
    if InCombatLockdown() then Notice("Hotbars can be changed after combat.") return false end
    if GetCursorInfo() then Notice("Finish moving the item on your cursor first.") return false end
    return true
end

-- The CVars touch mode sets, their touch values and their journal. One table: the main chunk
-- is close to Lua's limit of 200 locals.
local CVars = {}
-- The first two size the interface, the rest are gameplay preferences.
CVars.touch = {useUiScale = "1", uiScale = "1",
    -- Native touch is mouse input. Enable Blizzard's nearby interact target
    -- without relying on the gamepad-only default or pixel-perfect corpse taps.
    SoftTargetInteract = "3", SoftTargetInteractArc = "1", SoftTargetIconInteract = "1",
    lootUnderMouse = "0", alwaysCompareItems = "1",
    -- Nameplates are steadier tap targets than moving creature models.
    nameplateShowEnemies = "1"}

function CVars.Same(a, b)
    local x, y = tonumber(a), tonumber(b)
    if x and y then return x == y end
    return a == b
end

-- WoW keeps these CVars for the whole account, so their journal is account-wide too. Earlier
-- versions kept one per character, and a second character journaled the first one's touch
-- values: opting out on it left the interface at touch size. Those journals fold into the
-- account's here, where a value other than touch mode's own is the original and wins.
function CVars.Journal(db)
    WeHavePhonesTouchAccount = WeHavePhonesTouchAccount or {}
    local account = WeHavePhonesTouchAccount
    account.cvars, account.playerCVars = account.cvars or {}, account.playerCVars or {}
    for name, value in pairs(db.cvars or {}) do
        local kept, touch = account.cvars[name], CVars.touch[name]
        if kept == nil or (CVars.Same(kept, touch) and not CVars.Same(value, touch)) then account.cvars[name] = value end
    end
    if db.preferences then
        account.preferences = account.preferences or {}
        for name, value in pairs(db.preferences) do
            if account.preferences[name] == nil then account.preferences[name] = value end
        end
    end
    for name in pairs(db.playerCVars or {}) do account.playerCVars[name] = true end
    if account.rootScale == nil then account.rootScale = db.originalRootScale end
    db.cvars, db.preferences, db.playerCVars, db.originalRootScale = nil, nil, nil, nil
    return account
end

function CVars.Save(name)
    local current = GetCVar(name)
    if current == nil then return end
    local journal = WeHavePhonesTouchAccount.cvars
    if journal[name] == nil then journal[name] = current end
    SetCVar(name, CVars.touch[name])
end

-- Gameplay preferences touch mode sets on its first start. A value that differs from the one
-- touch mode set was the player's own choice, in the options or with /console. It stays,
-- including after opt-out.
function CVars.SavePreference(name)
    local account = WeHavePhonesTouchAccount
    account.preferences = account.preferences or {}
    local current = GetCVar(name)
    if current == nil or account.playerCVars[name] then return end
    -- Earlier versions set the value at every login without recording it.
    if account.cvars[name] ~= nil and not CVars.Same(current, account.preferences[name] or CVars.touch[name]) then
        account.playerCVars[name] = true
        return
    end
    CVars.Save(name)
    account.preferences[name] = GetCVar(name)
end

-- Returns the journaled values. A value other than touch mode's own was changed since, by the
-- player or the game, and stays. So does the root scale when the interface size stayed.
function CVars.Restore(account)
    local keptSize = false
    for name, value in pairs(account.cvars) do
        if not account.playerCVars[name] and CVars.Same(GetCVar(name), CVars.touch[name]) then
            SetCVar(name, value)
        elseif name == "uiScale" or name == "useUiScale" then
            keptSize = true
        end
    end
    if account.rootScale and not keptSize then UIParent:SetScale(account.rootScale) end
    account.cvars, account.preferences, account.rootScale = {}, nil, nil
end

-- Size of the native controls and the wheel, 1 at the default 150%. On a phone they change half
-- as much as the interface. The Windows app, for tablets, asks for fullControlScale: below the
-- default they shrink as much as the interface, and above it they grow as on a phone. Keep in
-- step with MobileTouchLayout.controlScale and TouchLayout::controlScale. It changes with the
-- interface size, so a size chosen in combat moves the wheel only once combat ends.
local controlScale = 1
-- The native toolbar's band at the top of wide games, in game heights at the default size.
local TOOLBAR_BAND = .14

local function UniformScale()
    if not enabled or InCombatLockdown() then return end
    local scale = math.max(.75, math.min(1.75, tonumber(WeHavePhonesTouchDB.touchScale) or 1.5))
    controlScale = addon.fullControlScale == true and math.min(scale/1.5, .5+scale/3) or .5+scale/3
    -- The whole UI inherits this scale. Do not multiply an already scaled parent.
    if math.abs(UIParent:GetScale() - scale) > .001 then UIParent:SetScale(scale) end
end

local function LayoutWidth()
    -- Reserve the outer thumb rails even on 4:3 and 16:10 displays.
    return math.min(UIParent:GetWidth()*.80, UIParent:GetHeight()*16/9)
end

local function CompactColumns()
    return UIParent:GetWidth()/UIParent:GetHeight()<1.25 and 3 or 4
end

local function ActionFit()
    local aspect = UIParent:GetWidth()/UIParent:GetHeight()
    if aspect<1.25 then return math.min(1, UIParent:GetHeight()/548) end
    if aspect<COMPACT then return math.min(1, UIParent:GetWidth()/760) end
    return math.min(1, LayoutWidth()/760)
end

-- Retail and Forever replace SetPoint, ClearAllPoints and SetScale on Edit Mode
-- frames with Lua that also updates snapping between bars. Running that Lua from
-- the addon taints the bars it touches, and Blizzard's own combat layout of the
-- main action bar is then blocked. The Base methods move a frame without it.
local function Anchor(object, ...) (object.SetPointBase or object.SetPoint)(object, ...) end
local function Unanchor(object) (object.ClearAllPointsBase or object.ClearAllPoints)(object) end
local function Rescale(object, scale) (object.SetScaleBase or object.SetScale)(object, scale) end
-- Action bars also replace Hide and SetShown with Edit Mode layout code.
local function Conceal(object) (object.HideBase or object.Hide)(object) end
local function Reveal(object, shown) (object.SetShownBase or object.SetShown)(object, shown) end

local function SetRelativeScale(object, scale, setter)
    -- Some stock frames, notably the map, ignore their parent's scale. Use
    -- the observed effective scale instead of assuming a UIParent child inherits it.
    local inherited = object:GetEffectiveScale()/math.max(.001, object:GetScale())
    local applyScale = setter or object.SetScaleBase or object.SetScale
    applyScale(object, scale*UIParent:GetEffectiveScale()/math.max(.001, inherited))
end

local function FitPanel(panel)
    if not panel or InCombatLockdown() then return end
    local scale = math.min(1, UIParent:GetWidth()*.94/panel:GetWidth(), UIParent:GetHeight()*.78/panel:GetHeight())
    SetRelativeScale(panel, scale)
    panel:ClearAllPoints()
    panel:SetPoint("CENTER", UIParent, "CENTER", 0, -UIParent:GetHeight()*.08/scale)
end

local function Panel(name, title, width, height)
    local panel = CreateFrame("Frame", name, UIParent, "BackdropTemplate")
    panel:SetSize(width, height)
    panel:SetPoint("CENTER")
    panel:SetFrameStrata("DIALOG")
    panel:EnableMouse(true)
    panel:SetClampedToScreen(true)
    panel:SetBackdrop({bgFile=WHITE, edgeFile=WHITE, edgeSize=1})
    panel:SetBackdropColor(.035, .086, .157, .98)
    panel:SetBackdropBorderColor(.55, .77, .97, .9)
    panel.brand = panel:CreateFontString(nil, "OVERLAY", "GameFontHighlightSmall")
    panel.brand:SetPoint("TOP", 0, -12)
    panel.brand:SetText("We|cff62b2f2Have|rPhones")
    panel.title = panel:CreateFontString(nil, "OVERLAY", "GameFontNormalLarge")
    panel.title:SetPoint("TOP", 0, -28)
    panel.title:SetTextColor(.93, .96, 1)
    panel.title:SetText(title)
    FitPanel(panel)
    tinsert(UISpecialFrames, name)
    panel:Hide()
    return panel
end

-- The app's raised keys: navy, or blue for the current choice, over a dark lip.
local KEY = {{.04, .14, .28}, {.09, .25, .42}, {.24, .40, .58}}
local ACTIVE = {{.06, .35, .69}, {.13, .45, .73}, {.46, .74, .96}}
local function PaintKey(button, active)
    local colors = active and ACTIVE or KEY
    local bottom, top, edge = colors[1], colors[2], colors[3]
    if button.face.SetGradient and CreateColor then
        button.face:SetGradient("VERTICAL", CreateColor(bottom[1], bottom[2], bottom[3], .97), CreateColor(top[1], top[2], top[3], .97))
    else button.face:SetVertexColor(top[1], top[2], top[3], .97) end
    button:SetBackdropBorderColor(edge[1], edge[2], edge[3], 1)
    local label = button:GetFontString()
    if label then label:SetTextColor(active and 1 or .93, active and 1 or .96, 1) end
    button.active = active and true or false
end

local function Button(parent, name, text, x, y, width, height, callback, template)
    local button = CreateFrame("Button", name, parent, template or "BackdropTemplate")
    button:SetSize(width, height)
    button:SetPoint("TOPLEFT", x, y)
    button:SetBackdrop({bgFile=WHITE, edgeFile=WHITE, edgeSize=1})
    button:SetBackdropColor(.024, .086, .176, 1)
    button.face = button:CreateTexture(nil, "BACKGROUND", nil, 1)
    button.face:SetTexture(WHITE)
    button.face:SetPoint("TOPLEFT", 1, -1)
    button.face:SetPoint("BOTTOMRIGHT", -1, 3)
    button:SetHighlightTexture(WHITE)
    button:GetHighlightTexture():SetVertexColor(.55, .77, .97, .22)
    local label = button:CreateFontString(nil, "OVERLAY", "GameFontHighlight")
    label:SetPoint("CENTER")
    label:SetWidth(width-12)
    label:SetText(text)
    button:SetFontString(label)
    PaintKey(button, false)
    if callback then button:SetScript("OnClick", callback) end
    return button
end

local function UpdatePager()
    if not pager then return end
    local current = C_ActionBar.GetActionBarPage()
    pager.label:SetText(tostring(current))
    -- Six dots show that more pages exist and which one is in use.
    for i, dot in ipairs(pager.dots) do
        if i == current then dot:SetVertexColor(.46, .74, .96, 1) else dot:SetVertexColor(.55, .62, .72, .55) end
    end
end

local function Chevron(button, direction)
    if not button.CreateLine then button:SetText(direction < 0 and "<" or ">") return end
    for _, y in ipairs({8, -8}) do
        local line = button:CreateLine(nil, "OVERLAY")
        line:SetThickness(3)
        line:SetColorTexture(.93, .96, 1, 1)
        line:SetStartPoint("CENTER", button, -4*direction, y)
        line:SetEndPoint("CENTER", button, 4*direction, 0)
    end
end

local function CreatePager()
    if pager then return end
    -- The pager is also the secure header that picks the next page for its chevrons.
    pager = CreateFrame("Frame", "WeHavePhonesTouchPager", UIParent, "SecureHandlerBaseTemplate")
    pager:SetSize(120, 48)
    pager.label = pager:CreateFontString(nil, "OVERLAY", "GameFontHighlight")
    pager.label:SetPoint("CENTER", 0, 4)
    pager.label:SetWidth(32)
    pager.dots = {}
    for i = 1, 6 do
        local dot = pager:CreateTexture(nil, "OVERLAY")
        dot:SetTexture(WHITE)
        dot:SetSize(3, 3)
        dot:SetPoint("CENTER", pager, "CENTER", (i-3.5)*5, -10)
        pager.dots[i] = dot
    end
    -- Blizzard's own increment skips the pages that enabled stock bars show, and touch controls
    -- hide those bars. Each chevron names its page itself, in combat as well, so the addon never
    -- writes Blizzard's VIEWABLE_ACTION_BAR_PAGES. Writing it tainted the Spellbook, whose casts
    -- were then blocked.
    for i, step in ipairs({-1, 1}) do
        local button = Button(pager, "WeHavePhonesTouchPage" .. i, "",
            (i-1)*76, 0, 44, 48, nil, "SecureActionButtonTemplate,BackdropTemplate")
        Chevron(button, step)
        button:RegisterForClicks("AnyUp", "AnyDown")
        button:SetAttribute("type", "actionbar")
        button:SetAttribute("action", 1)
        SecureHandlerWrapScript(button, "OnClick", pager,
            ("self:SetAttribute('action', (GetActionBarPage()+%d)%%6+1)"):format(5+step))
    end
    UpdatePager()
end

local function Collect()
    entries = {}
    if category == "Spells" then
        if retail then
            local bank = Enum.SpellBookSpellBank.Player
            for tab = 1, C_SpellBook.GetNumSpellBookSkillLines() do
                local line = C_SpellBook.GetSpellBookSkillLineInfo(tab)
                if line and not line.shouldHide and not line.offSpecID then
                    for slot = line.itemIndexOffset+1, line.itemIndexOffset+line.numSpellBookItems do
                        local info = C_SpellBook.GetSpellBookItemInfo(slot, bank)
                        if info and info.itemType == Enum.SpellBookItemType.Spell and not info.isPassive and not info.isOffSpec then
                            local bookSlot = slot
                            -- Forever keeps Classic spell ranks, so every rank shares one name.
                            local rank = info.subName
                            if (not rank or rank == "") and C_Spell and C_Spell.GetSpellSubtext then
                                rank = C_Spell.GetSpellSubtext(info.spellID)
                            end
                            tinsert(entries, {name=info.name, rank=rank ~= "" and rank or nil, icon=info.iconID,
                                key="spell:" .. tostring(info.spellID),
                                pickup=function() C_SpellBook.PickupSpellBookItem(bookSlot, bank) end})
                        end
                    end
                end
            end
        else
            for tab = 1, GetNumSpellTabs() do
                local _, _, offset, count, _, offSpec, hidden = GetSpellTabInfo(tab)
                if (not offSpec or offSpec == 0) and not hidden then
                    for slot = offset + 1, offset + count do
                        local kind, spellID = GetSpellBookItemInfo(slot, BOOKTYPE_SPELL)
                        if kind == "SPELL" and not IsPassiveSpell(slot, BOOKTYPE_SPELL) then
                            local name, rank = GetSpellBookItemName(slot, BOOKTYPE_SPELL)
                            local bookSlot = slot
                            if name then tinsert(entries, {name=name, rank=rank ~= "" and rank or nil,
                                icon=GetSpellBookItemTexture(slot, BOOKTYPE_SPELL), key="spell:" .. tostring(spellID),
                                pickup=function() PickupSpellBookItem(bookSlot, BOOKTYPE_SPELL) end}) end
                        end
                    end
                end
            end
        end
    elseif category == "Items" then
        -- Equipped trinkets with a use effect come first, so they can be activated from a bar.
        local itemSpell = (C_Item and C_Item.GetItemSpell) or GetItemSpell
        for index, invSlot in ipairs({INVSLOT_TRINKET1 or 13, INVSLOT_TRINKET2 or 14}) do
            local itemID = GetInventoryItemID("player", invSlot)
            if itemID and not IsInventoryItemLocked(invSlot) and (not itemSpell or itemSpell(itemID)) then
                local equipped = invSlot
                local name = (retail and C_Item.GetItemInfo or GetItemInfo)(GetInventoryItemLink("player", invSlot) or itemID) or "Trinket"
                tinsert(entries, {name=name .. "\nTrinket " .. index, icon=GetInventoryItemTexture("player", invSlot),
                    key="item:" .. tostring(itemID), pickup=function() PickupInventoryItem(equipped) end})
            end
        end
        for bag = 0, LastPlayerBag() do
            for slot = 1, C_Container.GetContainerNumSlots(bag) do
                local info = C_Container.GetContainerItemInfo(bag, slot)
                if info and not info.isLocked then
                    local bagID, bagSlot = bag, slot
                    local name = (retail and C_Item.GetItemInfo or GetItemInfo)(info.hyperlink or info.itemID) or "Item"
                    tinsert(entries, {name=name, icon=info.iconFileID, key="item:" .. tostring(info.itemID),
                        pickup=function() C_Container.PickupContainerItem(bagID, bagSlot) end})
                end
            end
        end
    else
        local account, character = GetNumMacros()
        for i = 1, (MAX_ACCOUNT_MACROS or 120) + character do
            if i <= account or i > (MAX_ACCOUNT_MACROS or 120) then
                local macro = i
                local name, icon = GetMacroInfo(macro)
                if name then tinsert(entries, {name=name, icon=icon, key="macro:" .. macro,
                    pickup=function() PickupMacro(macro) end}) end
            end
        end
    end
end

-- Where each action already sits on the bars the touch layout shows: the wheel's rings
-- when it is on, otherwise the six pages of the main bar and its current form page.
local function BarPlaces()
    local places = {}
    local function Add(slot, label)
        local kind, id = GetActionInfo(slot)
        if not kind or not id then return end
        local key = kind .. ":" .. tostring(id)
        places[key] = places[key] or label
        if kind == "spell" and FindBaseSpellByID then
            local base = FindBaseSpellByID(id)
            if base and base ~= id then places["spell:" .. base] = places["spell:" .. base] or label end
        end
    end
    if WheelWanted and WheelWanted() then
        local page = SecureCmdOptionParse and tonumber((SecureCmdOptionParse(WHEEL_PAGES))) or 0
        for ring = 1, WHEEL_RINGS do
            local first = WHEEL_FIRST-1 + (ring-1)*WHEEL_SLOTS
            for i = 1, WHEEL_SLOTS do
                local action = first + i
                if ring == 1 and page > 0 then
                    local bar, slot = page, i
                    if page == 4 then bar, slot = math.floor((i-1)/3) + 1, 9 + (i-1)%3 + 1 end
                    action = ({48, 24, 36})[bar] + slot
                end
                Add(action, "Ring " .. ring)
            end
        end
        if addon.extraBar then for i = 1, 12 do Add(60+i, "Extra bar") end end
    else
        local bonus = GetBonusBarOffset and GetBonusBarOffset() or 0
        if bonus > 0 then
            for i = 1, 12 do Add((5+bonus)*12 + i, "Bar 1") end
        end
        for bar = 1, 6 do
            for i = 1, 12 do Add((bar-1)*12 + i, "Bar " .. bar) end
        end
    end
    return places
end

local function Snapshot(slot)
    local kind, id, subtype = GetActionInfo(slot)
    return {slot=slot, kind=kind, id=id, subtype=subtype}
end

local function Place(entry)
    if not selectedSlot or not CanEdit() then return end
    local previous = Snapshot(selectedSlot)
    entry.pickup()
    if not GetCursorInfo() then Notice("That action could not be picked up.") return end
    PlaceAction(selectedSlot)
    ClearCursor()
    undo = previous
    editor:Hide()
end

local function ClearSlot()
    if not selectedSlot or not CanEdit() then return end
    undo = Snapshot(selectedSlot)
    PickupAction(selectedSlot)
    ClearCursor()
    editor:Hide()
end

local function Undo()
    if not undo or not CanEdit() then return end
    local previous = Snapshot(undo.slot)
    if not undo.kind then PickupAction(undo.slot)
    elseif undo.kind == "spell" then (retail and C_Spell.PickupSpell or PickupSpell)(undo.id)
    elseif undo.kind == "item" then (retail and C_Item.PickupItem or PickupItem)(undo.id)
    elseif undo.kind == "macro" then PickupMacro(undo.id)
    else Notice("This action type must be restored from its own game window.") return end
    if undo.kind and not GetCursorInfo() then Notice("That action is no longer available.") return end
    if undo.kind then PlaceAction(undo.slot) end
    ClearCursor()
    undo = previous
    if editor then editor:Hide() end
end

RefreshEditor = function()
    Collect()
    local places = BarPlaces()
    local pages = math.max(1, math.ceil(#entries / 6))
    page = math.max(1, math.min(page, pages))
    editor.title:SetText("Choose action for slot " .. selectedSlot)
    editor.page:SetText(category .. "  " .. page .. " / " .. pages)
    for i, button in ipairs(editor.choices) do
        local entry = entries[(page - 1) * 6 + i]
        button.entry = entry
        button:SetShown(entry ~= nil)
        local place = entry and entry.key and places[entry.key]
        if entry then
            button.icon:SetTexture(entry.icon)
            -- The rank goes on its own white line under the gold name.
            button.label:SetText(entry.rank and entry.name .. "\n|cffffffff" .. entry.rank .. "|r" or entry.name)
        end
        button.check:SetShown(place ~= nil)
        button.place:SetText(place or "")
    end
    editor.empty:SetShown(#entries == 0)
    editor.undo:SetEnabled(undo ~= nil)
    for _, tab in ipairs(editor.tabs) do PaintKey(tab, tab.category == category) end
end

OpenEditor = function(button)
    if not enabled or not CanEdit() then return end
    local slot = button.action
    if not slot then return end
    selectedSlot, page = slot, 1
    if not editor then
        editor = Panel("WeHavePhonesTouchEditor", "Choose action", 450, 384)
        editor.choices, editor.tabs = {}, {}
        for i, text in ipairs({"Spells", "Items", "Macros"}) do
            local tab = Button(editor, nil, text, 18 + (i - 1) * 138, -48, 132, 32, function()
                category, page = text, 1
                RefreshEditor()
            end)
            tab.category = text
            editor.tabs[i] = tab
        end
        for i = 1, 6 do
            local choice = Button(editor, "WeHavePhonesTouchChoice" .. i, "",
                18 + ((i - 1) % 2) * 210, -94 - math.floor((i - 1) / 2) * 66, 204, 60,
                function(self) if self.entry then Place(self.entry) end end)
            choice.icon = choice:CreateTexture(nil, "ARTWORK")
            choice.icon:SetSize(36, 36)
            choice.icon:SetPoint("LEFT", 8, 0)
            choice.label = choice:CreateFontString(nil, "OVERLAY", "GameFontNormal")
            choice.label:SetPoint("LEFT", 50, 0)
            choice.label:SetWidth(146)
            choice.label:SetJustifyH("LEFT")
            -- Marks a choice that is already on one of the bars, and names the first bar.
            choice.check = choice:CreateTexture(nil, "OVERLAY")
            choice.check:SetTexture("Interface\\RaidFrame\\ReadyCheck-Ready")
            choice.check:SetSize(16, 16)
            choice.check:SetPoint("BOTTOMRIGHT", choice.icon, "BOTTOMRIGHT", 4, -4)
            choice.place = choice:CreateFontString(nil, "OVERLAY", "GameFontNormalSmall")
            choice.place:SetPoint("TOPRIGHT", -6, -5)
            choice.place:SetTextColor(.45, .9, .45)
            editor.choices[i] = choice
        end
        editor.empty = editor:CreateFontString(nil, "OVERLAY", "GameFontHighlight")
        editor.empty:SetPoint("CENTER")
        editor.empty:SetText("Nothing available in this category.")
        Button(editor, nil, "Previous", 18, -294, 102, 32, function() page=page-1 RefreshEditor() end)
        Button(editor, nil, "Next", 330, -294, 102, 32, function() page=page+1 RefreshEditor() end)
        editor.page = editor:CreateFontString(nil, "OVERLAY", "GameFontNormal")
        editor.page:SetPoint("TOP", 0, -304)
        Button(editor, nil, "Clear slot", 18, -338, 126, 32, ClearSlot)
        editor.undo = Button(editor, nil, "Undo", 162, -338, 126, 32, Undo)
        Button(editor, nil, "Cancel", 306, -338, 126, 32, function() editor:Hide() end)
    end
    RefreshEditor()
    FitPanel(editor)
    editor:Show()
end

local function SetTouchScale(scale)
    WeHavePhonesTouchDB.touchScale = scale
    if InCombatLockdown() then Notice("The interface size changes after combat.") return end
    UniformScale()
    Layout()
end

-- Compact chat shares the lower-left corner with movement. Its size key stays
-- beyond the stick and opens a centered conversation for reading and typing.
local CHAT_ROWS = 4
local chatLarge, chatSize, FitChatButtons, SetChatLarge, RaiseEditBox
local editBoxes, activeChatEdit = {}, nil
-- The client opens and closes the chat box while the world loads, and the Enter
-- that enters the world can open it just after. Chat opened before the world has
-- loaded, or that soon after, returns to compact when it closes.
local LOADING_CHAT_SECONDS = 10
local loadedAt, collapseAfterTyping = nil, false
-- Phosphor arrows-out-simple, then arrows-in-simple, as line segments in its 256-unit grid.
local CHAT_ICONS = {
    out = {{144, 112, 208, 48}, {160, 48, 208, 48}, {208, 48, 208, 96},
        {112, 144, 48, 208}, {96, 208, 48, 208}, {48, 208, 48, 160}},
    ["in"] = {{208, 48, 144, 112}, {144, 64, 144, 112}, {192, 112, 144, 112},
        {48, 208, 112, 144}, {112, 192, 112, 144}, {64, 144, 112, 144}},
}

local function PaintChatSize()
    if not chatSize.lines then chatSize:SetText(chatLarge and "-" or "+") return end
    local unit = 16/256
    for i, segment in ipairs(CHAT_ICONS[chatLarge and "in" or "out"]) do
        local line = chatSize.lines[i]
        line:SetStartPoint("CENTER", chatSize, (segment[1]-128)*unit, (128-segment[2])*unit)
        line:SetEndPoint("CENTER", chatSize, (segment[3]-128)*unit, (128-segment[4])*unit)
    end
end

local function ChatRows(rows)
    local size = ChatFrame1.GetFont and select(2, ChatFrame1:GetFont())
    local spacing = ChatFrame1.GetSpacing and ChatFrame1:GetSpacing() or 0
    return rows*((tonumber(size) or 14)+spacing)+4
end

local function PositionChat()
    if not enabled or not ChatFrame1 or positioningChat then return end
    if InCombatLockdown() and ChatFrame1:IsProtected() then return end
    -- Leave chat to Edit Mode while the player drags or resizes it.
    local resize = ChatFrame1.EditModeResizeButton
    if ChatFrame1.isDragging or resize and resize:GetButtonState() == "PUSHED" then return end
    positioningChat = true
    local db = WeHavePhonesTouchDB
    if not db.chat then
        local point, relative, relativePoint, x, y = ChatFrame1:GetPoint(1)
        db.chat = {point=point, relative=relative and relative:GetName(), relativePoint=relativePoint,
            x=x, y=y, width=ChatFrame1:GetWidth(), height=ChatFrame1:GetHeight()}
    end
    -- Chat the player moved or resized in Edit Mode keeps that place while compact, also after
    -- touch is turned off. db.chat.edit holds that place, which the large view returns to.
    local ok, edited = pcall(function()
        local chat, setting = ChatFrame1, Enum.EditModeChatFrameSetting
        -- Before Edit Mode has loaded its layout, every frame reports a moved position.
        if not chat.IsInDefaultPosition or not chat:IsInitialized() then return false end
        if not chat:IsInDefaultPosition() then return true end
        -- Compare the size with the preset in use, or with the default preset for saved layouts.
        local layout = EditModeManagerFrame:GetActiveLayoutInfo()
        local map = EditModePresetLayoutManager:GetPresetLayoutMapByIndex(
            layout.layoutType == Enum.EditModeLayoutType.Preset and layout.layoutIndex or C_EditMode.GetEditModeDefaultLayout())
        local default = chat.systemIndex and map[chat.system][chat.systemIndex] or map[chat.system]
        for _, key in ipairs({"WidthHundreds", "WidthTensAndOnes", "HeightHundreds", "HeightTensAndOnes"}) do
            if chat:HasSetting(setting[key]) and chat:GetSettingValue(setting[key], true) ~= default.settings[setting[key]] then
                return true
            end
        end
        return false
    end)
    edited = ok and edited
    if not edited then
        db.chat.edit = nil
    elseif not chatLarge and not db.chat.large then
        local point, relative, relativePoint, x, y = ChatFrame1:GetPoint(1)
        db.chat.edit = {point=point, relative=relative and relative:GetName(), relativePoint=relativePoint,
            x=x, y=y, width=ChatFrame1:GetWidth(), height=ChatFrame1:GetHeight()}
    end
    if edited and not chatLarge then
        if db.chat.large then
            -- Back from the large view.
            local place = db.chat.edit
            if place then
                Unanchor(ChatFrame1)
                Anchor(ChatFrame1, place.point, (place.relative and _G[place.relative]) or UIParent,
                    place.relativePoint, place.x, place.y)
                ChatFrame1:SetSize(place.width, place.height)
            end
            db.chat.large = nil
        end
    else
        db.chat.large = edited and chatLarge or nil
        if not InCombatLockdown() and ChatFrame1.BreakFromFrameManager then ChatFrame1:BreakFromFrameManager() end
        Unanchor(ChatFrame1)
        local height, screenWidth = UIParent:GetHeight(), UIParent:GetWidth()
        local party = PartyFrame and PartyFrame.MemberFrame1 and PartyFrame.MemberFrame1:IsShown()
        local left, top = 40, height*.78
        -- Match the native stick's largest possible bounds, including its margin.
        -- Keep the size key's expanded hit area beyond its right edge on tablets too.
        -- An ultrawide guest can be letterboxed inside a taller landscape display.
        local controlHeight = math.max(height, screenWidth/COMPACT)
        local radius = math.min(controlHeight*(screenWidth/height<1.6 and .12 or .13), screenWidth*.13)*controlScale
        local stickRight = math.max(radius*1.2+screenWidth*.025, screenWidth*.12)+radius*1.2
        local width = math.max(math.min(300, LayoutWidth()*.34), stickRight-left+16)
        local chatHeight = math.min(ChatRows(CHAT_ROWS), height*.14)
        if chatLarge then
            width = math.min(560, LayoutWidth()*.65)
            left = (screenWidth-width)/2
            top = math.max(height*.20, activeChatEdit and 0 or unitBottom+38,
                party and not activeChatEdit and height*.34+32 or 0)
            if activeChatEdit then
                RaiseEditBox(activeChatEdit)
                local relative = activeChatEdit:GetEffectiveScale()/UIParent:GetEffectiveScale()
                local editBottom = height*TOOLBAR_BAND*controlScale+6+activeChatEdit:GetHeight()*relative
                -- Tabs sit above the conversation. Both stay below the raised input.
                top = math.max(top, editBottom+36)
            end
            -- Landscape keyboards can cover more than half of the display.
            chatHeight = math.min(ChatRows(11), math.max(1, height*(activeChatEdit and .42 or .70)-top))
        end
        Anchor(ChatFrame1, "TOPLEFT", UIParent, "CENTER", left-screenWidth/2, height/2-top)
        ChatFrame1:SetSize(width, chatHeight)
    end
    -- Compact chat shares the movement corner. Its tabs take no touches there, so a
    -- stray press or drag cannot switch tabs or pull one out into its own window.
    for _, name in ipairs(CHAT_FRAMES or {}) do
        local tab = _G[name.."Tab"]
        if tab and not tab:IsProtected() then tab:EnableMouse((chatLarge or edited) and true or false) end
    end
    if not chatTabsHooked and FCF_OpenTemporaryWindow then
        -- Whisper tabs opened later start with the mouse enabled.
        hooksecurefunc("FCF_OpenTemporaryWindow", function() if not positioningChat then PositionChat() end end)
        chatTabsHooked = true
    end
    if chatSize then
        chatSize:ClearAllPoints()
        if chatLarge then chatSize:SetPoint("TOPLEFT", ChatFrame1, "TOPRIGHT", 6, 0)
        else
            -- The action-page keys share the lower row. Keep this target above them.
            chatSize:SetPoint("BOTTOMLEFT", ChatFrame1, "TOPRIGHT", 6, 32)
        end
        PaintChatSize()
        chatSize:Show()
    end
    positioningChat = false
end

local actionTooltips = false
local function SetActionTooltips(show)
    actionTooltips = show
    if not show and buttons[GameTooltip:GetOwner()] then GameTooltip:Hide() end
end

local function PositionActionTooltip(button)
    if not enabled or not GameTooltip:IsOwned(button) then return end
    -- A touch leaves the mouse over the spell, including during cooldown refreshes.
    -- Only the native Inspect mode requests hotbar tooltips.
    if not actionTooltips then GameTooltip:Hide() return end
    if not ChatFrame1 then return end
    -- The default anchor kept a Tooltip position the player moved in Edit Mode. Leave it there.
    if GameTooltipDefaultContainer and GameTooltip:GetNumPoints() > 0
        and select(2, GameTooltip:GetPoint(1)) == GameTooltipDefaultContainer then return end
    -- Keep the owner and spell contents while replacing WoW's corner anchor.
    GameTooltip:SetAnchorType("ANCHOR_NONE")
    GameTooltip:ClearAllPoints()
    GameTooltip:SetPoint("BOTTOMLEFT", ChatFrame1, "BOTTOMLEFT", 0, 0)
end

-- Keep the pointer on tapped items and minimap markers. Only action buttons
-- need to lose their hover border while the pointer is still over them.
local function HookActionButton(button)
    if buttons[button] then return end
    buttons[button] = true
    local alpha
    button:HookScript("OnMouseUp", function(self, mouse)
        if mouse == "RightButton" then OpenEditor(self) return end
        if mouse ~= "LeftButton" or alpha then return end
        local highlight = self:GetHighlightTexture()
        if highlight then
            alpha = highlight:GetAlpha()
            highlight:SetAlpha(0)
        end
    end)
    button:HookScript("OnLeave", function(self)
        if not alpha then return end
        local highlight = self:GetHighlightTexture()
        if highlight then highlight:SetAlpha(alpha) end
        alpha = nil
    end)
    if button.SetTooltip then hooksecurefunc(button, "SetTooltip", PositionActionTooltip) end
end

local tooltipHooked
-- World tooltips open below the target frame, its auras and target of target, in the upper
-- left and clear of the thumb keys on the right. Chat is the fallback for unsupported layouts.
local function BelowTarget()
    if not SupportedLayout() or not TargetFrame or not TargetFrame:GetLeft() then return end
    local height = UIParent:GetHeight()
    local function Relative(object) return object:GetEffectiveScale()/UIParent:GetEffectiveScale() end
    local top = unitBottom
    if TargetFrame:IsShown() and TargetFrame.GetChildren then
        for _, child in ipairs({TargetFrame:GetChildren()}) do
            -- Restricted auras can make a child's position secret in combat. Skip that child.
            pcall(function()
                if child:IsShown() and child:GetBottom() then top = math.max(top, height-child:GetBottom()*Relative(child)) end
            end)
        end
    end
    return TargetFrame:GetLeft()*Relative(TargetFrame), top+4
end

local function PositionDefaultTooltip(tooltip)
    if not enabled or tooltip ~= GameTooltip or not ChatFrame1 then return end
    -- A Tooltip position the player set in Edit Mode wins over the touch layout.
    local container = GameTooltipDefaultContainer
    local ok, default = pcall(function() return not container.IsInDefaultPosition or container:IsInDefaultPosition() end)
    if container and ok and not default then
        for index = 1, tooltip:GetNumPoints() do
            local point, relativeTo, relativePoint, x, y = tooltip:GetPoint(index)
            if relativeTo == container then
                -- Keep only Blizzard's corner, without a point left from an earlier touch tooltip.
                tooltip:ClearAllPoints()
                tooltip:SetPoint(point, container, relativePoint, x, y)
                return
            end
        end
    end
    -- Blizzard's default anchor adds the Edit Mode corner without clearing the point set here
    -- for the last tooltip. Clear first, so a failure below can never leave both points and
    -- stretch the tooltip across the screen.
    tooltip:SetAnchorType("ANCHOR_NONE")
    tooltip:ClearAllPoints()
    local ok, left, top = pcall(BelowTarget)
    if ok and left then
        local relative = tooltip:GetEffectiveScale()/UIParent:GetEffectiveScale()
        tooltip:SetPoint("TOPLEFT", UIParent, "TOPLEFT", left/relative, -top/relative)
    else
        tooltip:SetPoint("BOTTOMLEFT", ChatFrame1, "BOTTOMLEFT", 0, 0)
    end
end

-- A tapped chat link keeps the pointer resting on it. Addons such as Questie show a hover
-- tooltip for the link, which then stays open beside the window the tap opened.
local function HideChatLinkHover()
    if not enabled then return end
    local owner = GameTooltip:GetOwner()
    if not owner then return end
    for _, name in ipairs(CHAT_FRAMES or {}) do
        if owner == _G[name] then GameTooltip:Hide() return end
    end
end

-- The app rests the pointer in the top-left corner after a camera drag. Over the world there,
-- anything passing under it would show a tooltip. This blank frame catches the pointer instead.
local pointerRest
local function ShowPointerRest(show)
    if show and not pointerRest then
        pointerRest = CreateFrame("Frame", "WeHavePhonesTouchPointerRest", UIParent)
        pointerRest:SetFrameStrata("TOOLTIP")
        pointerRest:SetPoint("TOPLEFT", UIParent, "TOPLEFT", 0, 0)
        pointerRest:EnableMouse(true)
        -- Mouselook starts with the pointer near the middle of the screen, which leaves it room to
        -- move every way, and WoW puts it back there when it ends. The first movement can arrive
        -- before mouselook starts, so the spot varies. A second blank frame covers that area until
        -- the app moves the pointer to the corner. It only stops hovering: clicks pass through, so
        -- a tap that ends the drag still reaches the world.
        local home = CreateFrame("Frame", "WeHavePhonesTouchPointerHome", pointerRest)
        home:SetPoint("CENTER", UIParent, "CENTER", 0, 0)
        home:EnableMouse(false)
        local catching, lastLook = false, 0
        home:SetScript("OnUpdate", function()
            if IsMouselooking() then lastLook = GetTime() end
            local catch = lastLook > 0 and GetTime() - lastLook < .3
            if catch ~= catching then
                catching = catch
                home:EnableMouse(catch)
                if catch and home.SetMouseClickEnabled then home:SetMouseClickEnabled(false) end
            end
        end)
        pointerRest.home = home
    end
    if not pointerRest then return end
    -- At least 8 game pixels at any interface size.
    local size = 8/pointerRest:GetEffectiveScale()
    pointerRest:SetSize(size, size)
    pointerRest.home:SetSize(size*40, size*40)
    pointerRest:SetShown(show)
end

-- Fit stock panels and their bags as one workspace. Never reparent secure frames,
-- replace their handlers, or change them in combat. Buying, trading and quest
-- decisions remain Blizzard's own buttons and confirmation dialogs.
local workspaceNames = {
    "CharacterFrame", "SpellBookFrame", "QuestLogFrame", "QuestLogDetailFrame", "QuestLogPopupDetailFrame",
    "PlayerSpellsFrame", "LegacySystemFrame", "ProfessionsBookFrame", "ProfessionsFrame",
    "PlayerTalentFrame", "FriendsFrame", "SocialUIFrame", "PVPFrame", "PVPParentFrame", "MacroFrame", "InspectFrame", "DressUpFrame",
    "GossipFrame", "QuestFrame", "MerchantFrame", "BankFrame", "MailFrame", "TradeFrame",
    "ClassTrainerFrame", "TradeSkillFrame", "CraftFrame", "AuctionFrame", "AuctionHouseFrame",
    "ItemTextFrame", "PetStableFrame", "TabardFrame", "GuildRegistrarFrame", "PetitionFrame", "TaxiFrame", "LootFrame", "WorldMapFrame", "StackSplitFrame",
}
local workspaceOriginal, workspaceHooks = {}, {}
local workspaceQueued, positioningWorkspace, workspaceSignature
local inventoryStrip

local function ShowBagPage(bag)
    if InCombatLockdown() then Notice("Bag pages are available after combat.") return end
    -- Closing a bag does not clear its cursor. A picked-up item can be carried
    -- to another bag page and placed with the next ordinary stock item click.
    local keyring = KEYRING_CONTAINER and bag == KEYRING_CONTAINER
    if bag ~= nil and not keyring and C_Container.GetContainerNumSlots(bag) <= 0 then return end
    CloseAllBags()
    if KEYRING_CONTAINER and CloseBag then CloseBag(KEYRING_CONTAINER) end
    if bag == nil then OpenAllBags()
    elseif keyring then
        ToggleBag(bag)
        -- Forever never opens an empty keyring. Keep the player's bags on screen.
        if IsBagOpen and not IsBagOpen(bag) then OpenAllBags() end
    else OpenBag(bag) end
    QueueWorkspace()
end

local function KeyringHasItems()
    if not KEYRING_CONTAINER or not ToggleBag then return false end
    for slot = 1, C_Container.GetContainerNumSlots(KEYRING_CONTAINER) do
        if C_Container.GetContainerItemInfo(KEYRING_CONTAINER, slot) then return true end
    end
    return false
end

local function InventoryStrip(bags)
    -- Retail's combined bag has its own inventory navigation. Preserve that mode.
    if #bags == 0 or (retail and ContainerFrameCombinedBags and ContainerFrameCombinedBags:IsShown()) or (editor and editor:IsShown()) then
        if inventoryStrip then inventoryStrip:Hide() end
        return 0
    end
    if not inventoryStrip then
        inventoryStrip = CreateFrame("Frame", "WeHavePhonesTouchInventory", UIParent)
        inventoryStrip:SetSize(434, 38)
        inventoryStrip:SetFrameStrata("DIALOG")
        inventoryStrip.bags, inventoryStrip.bank = {}, {}
        for bag = 0, LastPlayerBag() do
            local id = bag
            inventoryStrip.bags[bag+1] = Button(inventoryStrip, "WeHavePhonesTouchBag"..bag,
                bag == 0 and "Pack" or bag == 5 and "Reagents" or "Bag "..bag, bag*64, 0, 58, 38, function() ShowBagPage(id) end)
        end
        -- Forever has both the reagent bag and the keyring, so Keys follows All.
        local allX = (LastPlayerBag()+1)*64
        inventoryStrip.all = Button(inventoryStrip, "WeHavePhonesTouchAllBags", "All", allX, 0, 54, 38, function() ShowBagPage() end)
        inventoryStrip.keys = Button(inventoryStrip, "WeHavePhonesTouchKeys", "Keys", allX+60, 0, 54, 38,
            function() if KEYRING_CONTAINER and ToggleBag then ShowBagPage(KEYRING_CONTAINER) end end)
        for bag = 5, 11 do
            local id = bag
            inventoryStrip.bank[bag-4] = Button(inventoryStrip, "WeHavePhonesTouchBankBag"..bag,
                "Bank "..(bag-4), (bag-5)*54, -44, 50, 38, function() ShowBagPage(id) end)
        end
    end
    -- Modern banks use their own tabs, rather than Classic's bag IDs 5 through 11.
    local bank = not retail and BankFrame and BankFrame:IsShown()
    local rows = bank and 2 or 1
    local hasKeyring = KeyringHasItems()
    inventoryStrip:SetWidth((LastPlayerBag()+1)*64+(hasKeyring and 114 or 54))
    inventoryStrip.keys:SetShown(hasKeyring)
    local scale = math.min(1, UIParent:GetWidth()*.94/inventoryStrip:GetWidth())
    SetRelativeScale(inventoryStrip, scale)
    inventoryStrip:ClearAllPoints()
    inventoryStrip:SetPoint("TOP", UIParent, "CENTER", 0, UIParent:GetHeight()*.30/scale)
    -- One open container is a page. Several are All.
    local single = #bags == 1 and bags[1].GetID and bags[1]:GetID() or nil
    for i, button in ipairs(inventoryStrip.bags) do
        button:SetEnabled(C_Container.GetContainerNumSlots(i-1)>0)
        PaintKey(button, single == i-1)
    end
    PaintKey(inventoryStrip.all, single == nil)
    PaintKey(inventoryStrip.keys, single ~= nil and single == KEYRING_CONTAINER)
    for i, button in ipairs(inventoryStrip.bank) do
        button:SetShown(bank and true or false)
        button:SetEnabled(bank and C_Container.GetContainerNumSlots(i+4)>0)
        PaintKey(button, single == i+4)
    end
    inventoryStrip:Show()
    return (rows*44+6)*scale
end

local function RememberGeometry(object)
    local state = {scale=object:GetScale(), points={}}
    for i = 1, object:GetNumPoints() do
        state.points[i] = {object:GetPoint(i)}
    end
    return state
end

local function RestoreGeometry(object, state)
    Rescale(object, state.scale)
    Unanchor(object)
    for _, point in ipairs(state.points) do Anchor(object, unpack(point)) end
end

-- The main chunk is at Lua's 200 local limit, so this block keeps its own local.
do
-- A camera drag holds F12 for mouselook, but a focused edit box takes that key before the
-- binding sees it. Start mouselook from the box instead, so a drag still steers a player who
-- is typing during auto run and the draft keeps its focus.
local steering = setmetatable({}, {__mode = "k"})
local function SteerWhileTyping(editBox)
    if steering[editBox] then return end
    steering[editBox] = true
    editBox:HookScript("OnKeyDown", function(_, key)
        if key == "F12" and enabled and not IsModifierKeyDown() then MouselookStart() end
    end)
    editBox:HookScript("OnKeyUp", function(_, key)
        if key == "F12" and IsMouselooking() then MouselookStop() end
    end)
end

RaiseEditBox = function(editBox)
    if not enabled or not editBox or not SupportedLayout() then return end
    SteerWhileTyping(editBox)
    if activeChatEdit ~= editBox then
        activeChatEdit = editBox
        collapseAfterTyping = not chatLarge and (loadedAt == nil or GetTime()-loadedAt < LOADING_CHAT_SECONDS)
        SetChatLarge(true)
    end
    -- Keep the input below the toolbar and leave room for history above a tall keyboard.
    if not editBoxes[editBox] then
        local state = RememberGeometry(editBox)
        state.width = editBox:GetWidth()
        editBoxes[editBox] = state
    end
    local relative = editBox:GetEffectiveScale()/UIParent:GetEffectiveScale()
    editBox:ClearAllPoints()
    editBox:SetPoint("TOP", UIParent, "TOP", 0, -(TOOLBAR_BAND*controlScale*UIParent:GetHeight()+6)/relative)
    editBox:SetWidth(math.min(LayoutWidth()*.6, 560)/relative)
end
end

local function LowerEditBox(editBox)
    local state = editBox and editBoxes[editBox]
    if not state then return end
    RestoreGeometry(editBox, state)
    editBox:SetWidth(state.width)
    editBoxes[editBox] = nil
    if activeChatEdit == editBox then
        activeChatEdit = nil
        local large = chatLarge and not collapseAfterTyping
        collapseAfterTyping = false
        if enabled then SetChatLarge(large) end
    end
end

local function HudObject(name)
    if type(name) ~= "string" or name == "" then return end
    local object = _G
    for part in name:gmatch("[^.]+") do object = object and object[part] end
    return object
end

local function HudName(object)
    if not object then return "UIParent" end
    if object:GetName() and object:GetName() ~= "" then return object:GetName() end
    if PartyFrame then
        for i = 1, 4 do if object == PartyFrame["MemberFrame"..i] then return "PartyFrame.MemberFrame"..i end end
    end
    return "UIParent"
end

local function RememberHud(name, hide)
    local object = HudObject(name)
    if not object then return end
    local db = WeHavePhonesTouchDB
    db.hud = db.hud or {}
    if not db.hud[name] then
        local state = {scale=object.GetScale and object:GetScale(), alpha=object:GetAlpha(), points={}}
        if hide then state.shown = object:IsShown() end
        for i = 1, object:GetNumPoints() do
            local point, relative, relativePoint, x, y = object:GetPoint(i)
            state.points[i] = {point, HudName(relative), relativePoint, x, y}
        end
        db.hud[name] = state
    end
    if hide then
        if db.hud[name].shown == nil then db.hud[name].shown = object:IsShown() end
        Conceal(object)
        -- Blizzard shows the stock action bars again on a stance or form change, in combat
        -- too. A hidden parent keeps a parked bar out of sight whatever shows it.
        if hide == "park" and not InCombatLockdown() then
            local park = _G.WeHavePhonesTouchPark or CreateFrame("Frame", "WeHavePhonesTouchPark", UIParent)
            park:Hide()
            if object:GetParent() ~= park then
                db.hud[name].parent = db.hud[name].parent or HudName(object:GetParent())
                object:SetParent(park)
            end
        end
    end
end

-- Put a remembered HUD object back on its own anchors, optionally smaller.
local function ApplyHud(name, scale)
    local object, state = HudObject(name), WeHavePhonesTouchDB.hud and WeHavePhonesTouchDB.hud[name]
    if not object or not state then return end
    Rescale(object, state.scale*(scale or 1))
    Unanchor(object)
    for _, point in ipairs(state.points) do
        Anchor(object, point[1], HudObject(point[2]) or UIParent, point[3], point[4], point[5])
    end
end

local function RestoreHud()
    local states = WeHavePhonesTouchDB.hud or {}
    for name, state in pairs(states) do
        local object = HudObject(name)
        if object then
            if state.parent then object:SetParent(HudObject(state.parent) or UIParent) end
            if state.scale then Rescale(object, state.scale) end
            Unanchor(object)
            for _, point in ipairs(state.points) do
                Anchor(object, point[1], HudObject(point[2]) or UIParent, point[3], point[4], point[5])
            end
            if state.shown ~= nil then Reveal(object, state.shown) end
            if state.alpha ~= nil then object:SetAlpha(state.alpha) end
        end
        -- Missing frames have not been changed in this fresh UI session.
        states[name] = nil
    end
end

local function WorkspaceFrames()
    local panels, bags, seen = {}, {}, {}
    for _, name in ipairs(workspaceNames) do
        local object = _G[name]
        -- Retail's and Forever's loot window is an Edit Mode frame, placed by PlaceLoot instead.
        if object and object:IsShown() and not (retail and object == LootFrame) then
            panels[#panels+1] = object seen[object] = true
        end
    end
    -- Include only the visible stock containers, including bank bags and keyring.
    if ContainerFrame1 and ContainerFrame1.bags then
        for _, name in ipairs(ContainerFrame1.bags) do
            local object = _G[name]
            if object and object:IsShown() and not seen[object] then bags[#bags+1] = object seen[object] = true end
        end
    end
    if retail and ContainerFrameUtil_EnumerateContainerFrames then
        for _, object in ContainerFrameUtil_EnumerateContainerFrames() do
            if object:IsShown() and not seen[object] then bags[#bags+1] = object seen[object] = true end
        end
    end
    return panels, bags, seen
end

-- Forever's Character and Social windows draw their side tabs past their right
-- edge. Reserve that strip so the next window or bag never covers the tabs.
local function RightOverhang(object)
    local right = object:GetRight()
    if not right or not object.GetChildren then return 0 end
    local extra = 0
    for _, child in ipairs({object:GetChildren()}) do
        local childRight = child:IsShown() and child:GetRight()
        if childRight then extra = math.max(extra, childRight-right) end
    end
    return math.min(extra, 96)
end

local function PackWorkspace(panels, bags, scale, width, height)
    local places, x, y, columnWidth = {}, 0, 0, 0
    local function place(object, isBag)
        local w, h = object:GetWidth()*scale, object:GetHeight()*scale
        -- Classic spellbooks draw school tabs to the right and book tabs
        -- below their frame. Keep those controls inside the workspace too.
        if object == SpellBookFrame then w, h = w+48*scale, h+36*scale
        elseif not isBag then w = w+RightOverhang(object)*scale end
        if isBag then
            if y > 0 and y+h > height then x, y, columnWidth = x+columnWidth+8, 0, 0 end
        else
            if #places > 0 then x = x+columnWidth+8 end
            y, columnWidth = 0, 0
        end
        if x+w > width or y+h > height then return false end
        places[#places+1] = {object=object, x=x, y=y}
        columnWidth = math.max(columnWidth, w)
        y = y+h+8
        return true
    end
    for _, object in ipairs(panels) do if not place(object, false) then return end end
    -- Bags start in a separate column so item transfers never cover the destination.
    if #panels > 0 and #bags > 0 then x, y, columnWidth = x+columnWidth+8, 0, 0 end
    for _, object in ipairs(bags) do if not place(object, true) then return end end
    return places, x+columnWidth
end

LayoutWorkspace = function()
    if not enabled or not SupportedLayout() or InCombatLockdown() or positioningWorkspace then return end
    positioningWorkspace = true
    local panels, bags, visible = WorkspaceFrames()
    for object, state in pairs(workspaceOriginal) do
        if not visible[object] then RestoreGeometry(object, state) workspaceOriginal[object] = nil end
    end
    local stripHeight = InventoryStrip(bags)
    local width, height = UIParent:GetWidth()*.94, UIParent:GetHeight()*.78-stripHeight
    local places, used, scale
    for step = 100, 20, -2 do
        scale = step/100
        places, used = PackWorkspace(panels, bags, scale, width, height)
        if places then break end
    end
    if places then
        for _, place in ipairs(places) do
            local object = place.object
            if not workspaceOriginal[object] then workspaceOriginal[object] = RememberGeometry(object) end
            SetRelativeScale(object, scale)
            Unanchor(object)
            Anchor(object, "TOPLEFT", UIParent, "CENTER", (place.x-used/2)/scale,
                (UIParent:GetHeight()*.30-stripHeight-place.y)/scale)
        end
    end
    FitPanel(editor)
    positioningWorkspace = false
end

QueueWorkspace = function()
    if not enabled or workspaceQueued or positioningWorkspace then return end
    workspaceQueued = true
    C_Timer.After(0, function() workspaceQueued = false LayoutWorkspace() end)
end

-- Retail's and Forever's loot window opens in the middle of the screen, in combat too.
-- WoW anchors it again on every open, so this follows each open and panel update.
-- Its Base geometry methods leave Edit Mode's layout code alone. A loot window the
-- player moved in Edit Mode keeps that place. Touch.lua is at Lua's 200-local limit.
addon.PlaceLoot = function()
    if not enabled or not retail or not LootFrame or not LootFrame:IsShown() or LootFrame.isInEditMode then return end
    local ok, default = pcall(function()
        return not LootFrame.IsInDefaultPosition or not LootFrame:IsInitialized() or LootFrame:IsInDefaultPosition()
    end)
    if not ok or not default then return end
    Unanchor(LootFrame)
    Anchor(LootFrame, "CENTER", UIParent, "CENTER", 0, 0)
end

local function WatchWorkspace()
    if not SupportedLayout() then return end
    for _, name in ipairs({"ShowUIPanel", "HideUIPanel", "UpdateUIPanelPositions", "UpdateContainerFrameAnchors"}) do
        if _G[name] and not workspaceHooks[name] then
            hooksecurefunc(name, QueueWorkspace)
            workspaceHooks[name] = true
        end
    end
    if retail and LootFrame and LootFrame.Open and not workspaceHooks.loot then
        hooksecurefunc(LootFrame, "Open", addon.PlaceLoot)
        if UpdateUIPanelPositions then hooksecurefunc("UpdateUIPanelPositions", addon.PlaceLoot) end
        workspaceHooks.loot = true
    end
end

-- Lazy-loaded panels and dynamic bag heights also need fitting. Only changed
-- visibility or dimensions trigger a layout, without a frame-by-frame rewrite.
local workspaceElapsed = 0
frame:SetScript("OnUpdate", function(_, elapsed)
    if not enabled or not applied or not SupportedLayout() or InCombatLockdown() then return end
    workspaceElapsed = workspaceElapsed+elapsed
    if workspaceElapsed < .2 then return end
    workspaceElapsed = 0
    local panels, bags = WorkspaceFrames()
    local signature = {UIParent:GetWidth(), UIParent:GetHeight(), editor and editor:IsShown() and 1 or 0}
    for _, group in ipairs({panels, bags}) do
        for _, object in ipairs(group) do
            signature[#signature+1] = object:GetName() or tostring(object)
            signature[#signature+1] = object:GetWidth()
            signature[#signature+1] = object:GetHeight()
        end
    end
    signature = table.concat(signature, ":")
    if signature ~= workspaceSignature then workspaceSignature = signature QueueWorkspace() end
end)

-- Right of the wheel's touch area and under Jump, centered on the hub. Druids can have six
-- or more forms, so stances form a grid: up to three in one row, more in two. Sizes are
-- fractions of the wheel's unit, the game's height times the control size. Keep in step with MobileTouchLayout. A game wider than any
-- phone screen is letterboxed, and Jump then covers that corner, so stances stay in the
-- footer there.
local STANCE_ASPECT, STANCE_SIZE, STANCE_HEIGHT, STANCE_GAP = 2.4, .07, .12, .15
local stanceAnchors = {}
local function CornerStances()
    return WheelWanted() and UIParent:GetWidth()/UIParent:GetHeight() <= STANCE_ASPECT
end

-- Blizzard lays the containers out again only when the number of forms changes, and
-- then this runs again. Put back its own anchors when the stances leave the corner.
local function RestoreStanceGrid()
    for container, points in pairs(stanceAnchors) do
        container:ClearAllPoints()
        for _, point in ipairs(points) do container:SetPoint(unpack(point)) end
    end
    stanceAnchors = {}
end

local stanceHooked = {}
-- The grid is centered at centerY and at most tallest high. By default it has the whole corner.
local function PlaceStances(object, centerY, tallest)
    local hubX, hubY, wheelUnit = DefaultWheelHub()
    local left = hubX+WHEEL_HUB_X*wheelUnit+8
    local containers = object.shownButtonContainers or {}
    local count = math.max(1, #containers)
    local columns = count <= 3 and count or math.ceil(count/2)
    local rows = math.ceil(count/columns)
    local unit = containers[1] and containers[1]:GetWidth()*containers[1]:GetEffectiveScale()/object:GetEffectiveScale()
        or object:GetHeight()
    -- Jump keeps its bottom edge at every control size, so the grid never reaches higher
    -- than it does at the default size.
    tallest = tallest or math.min(STANCE_HEIGHT*wheelUnit, 2*((WHEEL_HUB_Y+STANCE_HEIGHT/2)*UIParent:GetHeight()-hubY))
    centerY = centerY or hubY
    local size = math.min(STANCE_SIZE*wheelUnit, (UIParent:GetWidth()-8-left)/(columns+(columns-1)*STANCE_GAP),
        tallest/(rows+(rows-1)*STANCE_GAP))
    local scale = math.max(.1, size/math.max(1, unit))
    SetRelativeScale(object, scale)
    for i, container in ipairs(containers) do
        if not stanceAnchors[container] then
            local points = {}
            for j = 1, container:GetNumPoints() do points[j] = {container:GetPoint(j)} end
            stanceAnchors[container] = points
        end
        -- Offsets are in the container's own units, a button's width plus the gap per step.
        local step = container:GetWidth()*(1+STANCE_GAP)
        container:ClearAllPoints()
        container:SetPoint("TOPLEFT", object, "TOPLEFT", ((i-1)%columns)*step, -math.floor((i-1)/columns)*step)
    end
    if #containers == 0 then
        -- No grid to arrange: the whole bar fits the corner instead.
        scale = math.max(.1, math.min(scale, (UIParent:GetWidth()-8-left)/math.max(1, object:GetWidth())))
        SetRelativeScale(object, scale)
        Unanchor(object)
        Anchor(object, "LEFT", UIParent, "BOTTOMLEFT", left/scale, centerY/scale)
    else
        local gridHeight = (rows+(rows-1)*STANCE_GAP)*size
        Unanchor(object)
        Anchor(object, "TOPLEFT", UIParent, "BOTTOMLEFT", left/scale, (centerY+gridHeight/2)/scale)
    end
    if not stanceHooked[object] and object.UpdateGridLayout then
        hooksecurefunc(object, "UpdateGridLayout", function() if not InCombatLockdown() then QueueHud() end end)
        stanceHooked[object] = true
    end
end

local positioningClassBars
local function PositionClassBars()
    if not enabled or InCombatLockdown() or positioningClassBars then return end
    positioningClassBars = true
    local bars, total = {}, 0
    -- Forever's totem bar is an Edit Mode system that Blizzard leaves at the bottom left.
    -- It goes with the stances. Edit Mode moves it again whenever it shows or hides.
    local totems = MultiCastActionBarFrame
    if totems and not totems.SetPointBase then totems = nil end
    if totems and not stanceHooked[totems] then
        totems:HookScript("OnShow", QueueHud)
        totems:HookScript("OnHide", QueueHud)
        hooksecurefunc(totems, "SetPoint", QueueHud)
        -- New totems add buttons to the bar.
        if MultiCastActionBarFrame_Update then hooksecurefunc("MultiCastActionBarFrame_Update", QueueHud) end
        stanceHooked[totems] = true
    end
    local totemsOwned = totems and addon.EditModeOwns("MultiCastActionBarFrame")
    if totemsOwned then totems:SetClampRectInsets(0, 0, 0, 0) end
    if totems and (totemsOwned or not totems:IsShown()) then totems = nil end
    local stanceOwned = addon.EditModeOwns("StanceBar")
    if stanceOwned then RestoreStanceGrid() end
    local petOwned = addon.EditModeOwns("PetActionBar")
    for _, name in ipairs({"StanceBar", "MultiCastActionBarFrame", "PetActionBar"}) do
        local object = _G[name]
        if name == "MultiCastActionBarFrame" then object = totems end
        if object and not (name == "StanceBar" and stanceOwned or name == "PetActionBar" and petOwned) then
            RememberHud(name)
            -- With the wheel, stances, forms and totems sit in the lower right corner beside it
            -- instead. Stances and totems share it in two bands when both are shown.
            local shared = totems and StanceBar and not stanceOwned and StanceBar:IsShown()
            local hubX, hubY, wheelUnit = DefaultWheelHub()
            local tallest = math.min(STANCE_HEIGHT*wheelUnit, 2*((WHEEL_HUB_Y+STANCE_HEIGHT/2)*UIParent:GetHeight()-hubY))
            if name == "StanceBar" and CornerStances() then
                PlaceStances(object, shared and hubY+tallest/4, shared and tallest/2)
            elseif object == totems and CornerStances() then
                local left = hubX+WHEEL_HUB_X*wheelUnit+8
                local band = shared and tallest/2 or tallest
                -- The bar keeps its full width with only a few totems known. Fit the buttons it shows,
                -- in the bar's own units, from Blizzard's layout: summon at 3, the active slots packed
                -- from 36 with 8 between them, and recall after the last active slot.
                local slots, size = object.numActiveSlots or 0, MultiCastSlotButton1 and MultiCastSlotButton1:GetWidth() or 30
                local from = MultiCastSummonSpellButton and MultiCastSummonSpellButton:IsShown() and 3 or 36
                local to = 36+slots*(size+8)-8
                if MultiCastRecallSpellButton and MultiCastRecallSpellButton:IsShown() then
                    to = to+8+MultiCastRecallSpellButton:GetWidth()
                end
                if slots == 0 then from, to = 0, object:GetWidth() end
                -- A totem button is no larger than a stance button. The bar's own height adds a margin.
                local scale = math.max(.1, math.min(STANCE_SIZE*wheelUnit/30, band/math.max(1, object:GetHeight()),
                    (UIParent:GetWidth()-8-left)/math.max(1, to-from)))
                SetRelativeScale(object, scale)
                -- The bar is clamped to the screen, and its empty right end would push the buttons
                -- back over the wheel. Clamp only the buttons.
                object:SetClampRectInsets(from, to-object:GetWidth(), 0, 0)
                Unanchor(object)
                Anchor(object, "LEFT", UIParent, "BOTTOMLEFT", left/scale-from, (shared and hubY-tallest/4 or hubY)/scale)
            else
                if name == "StanceBar" then RestoreStanceGrid() end
                if object == totems then object:SetClampRectInsets(0, 0, 0, 0) end
                bars[#bars+1] = object
                total = total+object:GetWidth()
            end
        end
    end
    -- Narrower games keep the page switcher at the footer's left end. The wheel hides it.
    local reserved = UIParent:GetWidth()/UIParent:GetHeight()<COMPACT and not WheelWanted() and 132*ActionFit() or 0
    local room = LayoutWidth()-32-reserved
    if WheelWanted() then
        -- The footer ends before the wheel's leftmost slot.
        local hubX, _, wheelUnit = DefaultWheelHub()
        room = math.max(60, math.min(room, hubX-(WHEEL_OUTER+WHEEL_SLOT/2)*wheelUnit-12
            -(UIParent:GetWidth()-LayoutWidth())/2-16-reserved))
    end
    local scale = math.min(1, room/math.max(1, total+12))
    local x = -LayoutWidth()/2+16+reserved
    for _, object in ipairs(bars) do
        SetRelativeScale(object, scale)
        Unanchor(object)
        Anchor(object, "BOTTOMLEFT", UIParent, "CENTER", x/scale,
            (math.max(12, 18*math.min(1, LayoutWidth()/760))-UIParent:GetHeight()/2)/scale)
        x = x+object:GetWidth()*scale+12
    end
    -- Possession replaces normal pet commands. Keep its native secure buttons
    -- in the same reserved strip, including the return-to-player action.
    if PossessActionBar and PetActionBar and not addon.EditModeOwns("PossessActionBar") then
        RememberHud("PossessActionBar")
        local _, _, _, petX, petY = PetActionBar:GetPoint(1)
        if petOwned then
            petX = x/scale
            petY = (math.max(12, 18*math.min(1, LayoutWidth()/760))-UIParent:GetHeight()/2)/scale
        end
        SetRelativeScale(PossessActionBar, scale)
        Unanchor(PossessActionBar)
        Anchor(PossessActionBar, "BOTTOMLEFT", UIParent, "CENTER", petX, petY)
    end
    positioningClassBars = false
end

local hudHooked, positioningHud, hudQueued, chatButtonsHooked
local trackerHooks = {}
local PositionHud
QueueHud = function()
    if not enabled or hudQueued or positioningHud then return end
    hudQueued = true
    C_Timer.After(0, function() hudQueued = false PositionHud() end)
end

-- The native toolbar's reserved regions, in fractions of the game's height. Keep these
-- in step with MobileTouchLayout: a band along the top with a minimap square at its right
-- end on wide games, and the right rail beside the centered layout on narrower ones.
-- Swing timers at most this share of the layout's width.
local SWING_WIDTH = .18
local MINIMAP_RESERVE, ZONE_GAP, AURA_ROW, AURA_ICON = .30, .012, 45, 35
local topHooks, auraLeft = {}, 0
local function HookTop(object)
    -- Edit Mode reapplies its anchors and frame sizes after login and layout changes.
    if not object or topHooks[object] then return end
    hooksecurefunc(object, "SetPoint", QueueHud)
    hooksecurefunc(object, "SetScale", QueueHud)
    topHooks[object] = {}
end

-- A Blizzard frame the player moved in Edit Mode keeps that place, also after touch controls are
-- turned off. The touch layout lets go of it, puts back its own scale and drops its saved state.
-- Further names are touch-placed parts of it, such as party members, which go back on their own
-- anchors. Resetting it in Edit Mode hands it back to the touch layout. During a drag it is not in
-- its new place yet. (No local: the main chunk is at Lua's 200-local limit.)
addon.IsEditModePlaced = function(object)
    if not object or not object.IsInDefaultPosition then return false end
    local ok, moved = pcall(function()
        return object.isDragging or object:IsInitialized() and not object:IsInDefaultPosition()
    end)
    return ok and moved
end

addon.EditModeOwns = function(system, ...)
    local object = _G[system]
    if not object or not object.IsInDefaultPosition then return false end
    if not topHooks[object] then HookTop(object) end
    if object.OnSystemPositionChange and not topHooks[object].editMode then
        hooksecurefunc(object, "OnSystemPositionChange", QueueHud)
        if object.ApplySystemAnchor then hooksecurefunc(object, "ApplySystemAnchor", QueueHud) end
        if object.SetScaleBase then
            hooksecurefunc(object, "SetScale", function()
                -- Touch uses SetScaleBase. The wrapper records Blizzard's configured scale.
                local state = WeHavePhonesTouchDB.hud and WeHavePhonesTouchDB.hud[system]
                if state then state.scale = object:GetScale() end
            end)
        end
        topHooks[object].editMode = true
    end
    if not addon.IsEditModePlaced(object) then return false end
    local states = WeHavePhonesTouchDB.hud
    if not states or object.isDragging or InCombatLockdown() then return true end
    for _, name in ipairs(select("#", ...) > 0 and {...} or {system}) do
        local part, state = HudObject(name), states[name]
        if part and state then
            if part ~= object then
                ApplyHud(name)
                if state.alpha then part:SetAlpha(state.alpha) end
            elseif state.scale and part:GetScale() ~= state.scale then
                -- Edit Mode stores offsets at scale 1 and applies them at the current scale.
                -- Rebase the live points as its SetScale wrapper would, without touching snap state.
                local current = part:GetScale()
                local points = {}
                for i = 1, part:GetNumPoints() do points[i] = {part:GetPoint(i)} end
                Rescale(part, state.scale)
                for _, point in ipairs(points) do
                    Anchor(part, point[1], point[2], point[3], point[4]*current/state.scale, point[5]*current/state.scale)
                end
            end
        end
        states[name] = nil
    end
    return true
end

local function ToolbarZone()
    return math.max(.42, math.min(.75, UIParent:GetWidth()/UIParent:GetHeight()-MINIMAP_RESERVE-.80))
end

local function RelativeScale(object)
    return object:GetEffectiveScale()/UIParent:GetEffectiveScale()
end

local minimapLeft, minimapBottom = 0, 0
local function PositionTopHud()
    local width, height = UIParent:GetWidth(), UIParent:GetHeight()
    local compact = width/height < COMPACT
    local rail = compact and (width-LayoutWidth())/2 or 0
    minimapLeft, minimapBottom = width-rail, 0
    if MinimapCluster then
        local scale = math.min(1, MINIMAP_RESERVE*height/math.max(1, MinimapCluster:GetWidth(), MinimapCluster:GetHeight()))
        -- A minimap the player moved or resized in Edit Mode stays as they set it, also after
        -- touch controls are turned off. The rest of the layout keeps the touch minimap's space.
        local ok, edited = pcall(function()
            return MinimapCluster.IsInDefaultPosition and (not MinimapCluster:IsInDefaultPosition()
                or MinimapCluster:GetSettingValue(Enum.EditModeMinimapSetting.Size) ~= 100)
        end)
        if ok and edited then
            if WeHavePhonesTouchDB.hud then WeHavePhonesTouchDB.hud.MinimapCluster = nil end
        else
            RememberHud("MinimapCluster")
            SetRelativeScale(MinimapCluster, scale)
            Unanchor(MinimapCluster)
            Anchor(MinimapCluster, "TOPRIGHT", UIParent, "TOPRIGHT", -rail/scale, 0)
        end
        minimapLeft = width-rail-MinimapCluster:GetWidth()*scale
        minimapBottom = MinimapCluster:GetHeight()*scale
        HookTop(MinimapCluster)
    end
    if not compact and UIWidgetTopCenterContainerFrame then
        -- Battleground scores and other top-center widgets start right below the toolbar. The app
        -- knows where it ends, also when part of it sits in a black bar above the game. For a
        -- toolbar the player moved there is no such spot, and the whole band stays free.
        local percent = math.floor((tonumber(WeHavePhonesTouchDB.touchScale) or 1.5)*100+.5)
        local bottom = addon.toolbarBottom and addon.toolbarBottom[percent] or TOOLBAR_BAND*controlScale
        RememberHud("UIWidgetTopCenterContainerFrame")
        Unanchor(UIWidgetTopCenterContainerFrame)
        Anchor(UIWidgetTopCenterContainerFrame, "TOP", UIParent, "TOP", 0,
            -(bottom*height+4)/RelativeScale(UIWidgetTopCenterContainerFrame))
        HookTop(UIWidgetTopCenterContainerFrame)
    end
    -- Player and target frames keep their own anchors. They shrink toward those anchors only
    -- when the target frame would reach the toolbar, or the minimap on narrower games.
    if PlayerFrame and TargetFrame then
        local right = compact and minimapLeft-8 or width-(MINIMAP_RESERVE+ZONE_GAP+ToolbarZone())*height-8
        local playerOwned = addon.EditModeOwns("PlayerFrame")
        local targetOwned = addon.EditModeOwns("TargetFrame")
        if not playerOwned then RememberHud("PlayerFrame") end
        if not targetOwned then RememberHud("TargetFrame") end
        if retail then
            -- Retail's Edit Mode stores screen positions in absolute UI units. Scaling
            -- the root alone can leave the unit frames in the stick or outside the game.
            local scale = math.min(1, (right-16)/(PlayerFrame:GetWidth()+TargetFrame:GetWidth()+8))
            for i, object in ipairs({PlayerFrame, TargetFrame}) do
                if not (i == 1 and playerOwned or i == 2 and targetOwned) then
                    SetRelativeScale(object, scale)
                    Unanchor(object)
                    Anchor(object, "TOPLEFT", UIParent, "TOPLEFT", (8+(i-1)*(PlayerFrame:GetWidth()*scale+8))/scale, -8/scale)
                end
            end
        else
            -- Classic Anniversary has Edit Mode too.
            if not playerOwned then ApplyHud("PlayerFrame") end
            if not targetOwned then ApplyHud("TargetFrame") end
            local edge = not targetOwned and TargetFrame:GetRight() and TargetFrame:GetRight()*RelativeScale(TargetFrame)
                or (232+TargetFrame:GetWidth())*RelativeScale(TargetFrame)
            local scale = math.max(.4, math.min(1, right/math.max(1, edge)))
            if scale < 1 then
                if not playerOwned then ApplyHud("PlayerFrame", scale) end
                if not targetOwned then ApplyHud("TargetFrame", scale) end
            end
        end
        HookTop(PlayerFrame)
        HookTop(TargetFrame)
        -- The tracker and chat start below the unit frames the touch layout placed.
        local bottom = height-100
        for i, object in ipairs({PlayerFrame, TargetFrame}) do
            if object:GetBottom() and not (i == 1 and playerOwned or i == 2 and targetOwned) then
                bottom = math.min(bottom, object:GetBottom()*RelativeScale(object))
            end
        end
        unitBottom = height-bottom
    end
end

local retailBuffRows = 1
local function BuffRows()
    if retail then
        -- Restrictions can begin before combat lockdown. Keep the last public
        -- spacing while aura access is restricted, including on restricted maps.
        if not C_Secrets or not C_Secrets.ShouldAurasBeSecret or C_Secrets.ShouldAurasBeSecret() then return retailBuffRows end
        local count = 0
        for i = 1, 40 do
            if C_Secrets.ShouldUnitAuraIndexBeSecret and C_Secrets.ShouldUnitAuraIndexBeSecret("player", i, "HELPFUL") then return retailBuffRows end
            local ok, aura = pcall(C_UnitAuras.GetBuffDataByIndex, "player", i)
            if not ok or (canaccessvalue and not canaccessvalue(aura)) then return retailBuffRows end
            if not aura then break end
            count = count+1
        end
        retailBuffRows = math.max(1, math.ceil(count/11))
        return retailBuffRows
    end
    local count = 0
    for i = 1, 40 do
        local aura = UnitBuff and UnitBuff("player", i)
        if not aura then break end
        count = count+1
    end
    return math.max(1, math.ceil(count/11))
end

local PositionTracker
local trackerSpace
local PositionAuras
local positioningTracker, trackerQueue, trackerStarved, aurasQueued
local function QueueAuras()
    if not enabled or aurasQueued then return end
    aurasQueued = true
    C_Timer.After(0, function()
        aurasQueued = false
        PositionAuras()
    end)
end
-- Auras are not protected. They follow buff changes in combat as well.
PositionAuras = function()
    if not enabled or not SupportedLayout() then return end
    local width, height = UIParent:GetWidth(), UIParent:GetHeight()
    local compact = width/height < COMPACT
    -- Wide games: right-aligned under the toolbar band. Narrower games: under the minimap,
    -- clear of Target, Use and Jump, which can be wider than the rail.
    local right = compact and math.max((width-LayoutWidth())/2, width*.16)+4 or (MINIMAP_RESERVE+ZONE_GAP)*height
    local top = compact and minimapBottom+4 or TOOLBAR_BAND*controlScale*height+4
    local rows = BuffRows()
    auraLeft = width-right-11*AURA_ICON
    for _, aura in ipairs({{"BuffFrame", 0, 0}, {"DebuffFrame", 0, rows*AURA_ROW}}) do
        local object = _G[aura[1]]
        -- A frame the player moved in Edit Mode stays there, also after touch controls are
        -- turned off. Resetting it in Edit Mode returns it to the touch position.
        local ok, default = pcall(function() return not object.IsInDefaultPosition or object:IsInDefaultPosition() end)
        if object and ok and not default then
            if WeHavePhonesTouchDB.hud then WeHavePhonesTouchDB.hud[aura[1]] = nil end
            HookTop(object)
        elseif object then
            RememberHud(aura[1])
            local relative = RelativeScale(object)
            Unanchor(object)
            Anchor(object, "TOPRIGHT", UIParent, "TOPRIGHT", -(right+aura[2])/relative, -(top+aura[3])/relative)
            HookTop(object)
        end
    end
    -- The tracker may be an addon's scaled frame. Refit it after combat.
    if PositionTracker and not InCombatLockdown() then PositionTracker() end
end

local partyHooked
local function PositionParty()
    if not PartyFrame then return end
    if not partyHooked and PartyFrame.Layout then
        hooksecurefunc(PartyFrame, "Layout", QueueHud)
        partyHooked = true
    end
    if addon.EditModeOwns("PartyFrame", "PartyFrame.MemberFrame1", "PartyFrame.MemberFrame2",
        "PartyFrame.MemberFrame3", "PartyFrame.MemberFrame4", "PartyFrame.Background") then
        PositionChat()
        return
    end
    local width, maxWidth = UIParent:GetWidth(), 128
    for i = 1, 4 do
        local member = PartyFrame["MemberFrame"..i]
        if member then maxWidth = math.max(maxWidth, member:GetWidth()) end
    end
    local available = math.min(width*.76, minimapLeft-width*.025-16)
    if width/UIParent:GetHeight() >= COMPACT then available = math.min(available, auraLeft-width*.025-16) end
    -- Reserve pet and aura space as well as the 53-pixel stock unit button.
    local scale = math.min(1, math.max(1, available)/(maxWidth*4+42), UIParent:GetHeight()*.125/104)
    for i = 1, 4 do
        local member = PartyFrame["MemberFrame"..i]
        if member then
            RememberHud("PartyFrame.MemberFrame"..i)
            SetRelativeScale(member, scale)
            Unanchor(member)
            Anchor(member, "TOPLEFT", UIParent, "CENTER",
                (-width*.475+(i-1)*(maxWidth+14)*scale)/scale, UIParent:GetHeight()*.32/scale)
        end
    end
    if PartyFrame.Background then RememberHud("PartyFrame.Background") PartyFrame.Background:SetAlpha(0) end
    PositionChat()
end

PositionTracker = function()
    if not enabled or not SupportedLayout() or positioningTracker then return end
    local name = retail and "ObjectiveTrackerFrame" or (WatchFrame and "WatchFrame" or "QuestWatchFrame")
    local object = _G[name]
    if not object then return end
    -- Never move it in combat. On Retail that makes Blizzard's tracker and Edit Mode
    -- updates run tainted. Their secret aura reads failed and closed the loot window.
    -- Combat's end lays the HUD out again.
    if InCombatLockdown() then return end
    positioningTracker = true
    local ok, problem = pcall(function()
        RememberHud(name)
        -- Upper left, under the player frame and whatever hangs below it, and above
        -- the movement stick. The width stays under the player frame, clear of the
        -- target frame's auras.
        local screenWidth, screenHeight = UIParent:GetWidth(), UIParent:GetHeight()
        local below = unitBottom
        -- Only frames in their touch place count. The pet frame and class bars follow the player frame.
        local player = not addon.IsEditModePlaced(PlayerFrame)
        local party = PartyFrame and not addon.IsEditModePlaced(PartyFrame)
        for _, object in ipairs({player and PlayerFrame or false, player and PetFrame or false,
            player and PlayerFrameBottomManagedFramesContainer or false, party and PartyFrame.MemberFrame1 or false,
            party and PartyFrame.MemberFrame4 or false}) do
            if object and object:IsShown() and object:GetBottom() then
                below = math.max(below, screenHeight-object:GetBottom()*RelativeScale(object))
            end
        end
        local controlHeight = math.max(screenHeight, screenWidth/COMPACT)
        local radius = math.min(controlHeight*(screenWidth/screenHeight<1.6 and .12 or .13), screenWidth*.13)*controlScale
        local stickTop = screenHeight*(screenWidth/screenHeight<1.6 and .68 or .70)-radius*1.2
        local columnWidth = math.min(LayoutWidth()*.30, math.max(160,
            player and PlayerFrame and PlayerFrame:GetRight() and PlayerFrame:GetRight()*RelativeScale(PlayerFrame)-8 or 0))
        -- Distances from the top edge become offsets from UIParent's center.
        local top = screenHeight-(below+8)
        local height = math.max(32, top-(screenHeight-stickTop)-12)
        local x, y = 8-screenWidth/2, top-screenHeight/2
        -- A tracker the player moves in Edit Mode stays there, in combat too, because Edit Mode
        -- takes it out of the right-hand container itself. Resetting it in Edit Mode returns it
        -- to the touch layout. During a drag it is not in its moved place yet.
        local ok, editMode = pcall(function()
            return object.IsInDefaultPosition and (object.isDragging
                or object:IsInitialized() and not object:IsInDefaultPosition())
        end)
        if ok and editMode then
            -- Edit Mode anchors it again when touch is turned off. Its own scale keeps the
            -- moved place the same size in every session.
            local state = WeHavePhonesTouchDB.hud[name]
            state.detached = true
            if not object.isDragging and state.scale then Rescale(object, state.scale) end
        elseif name == "WatchFrame" then
            -- MoP fills the space down to its parent's bottom in WatchFrame_Update.
            -- Give it a bounded parent with the same effective scale. Scaling the
            -- tracker alone mixes those coordinates and feeds its growing height
            -- back into the next fit.
            local state = WeHavePhonesTouchDB.hud[name]
            if not state.parent then state.parent = HudName(object:GetParent()) end
            if not trackerSpace then trackerSpace = CreateFrame("Frame", "WeHavePhonesTouchTrackerSpace", UIParent) end
            local scale = math.min(1, columnWidth/math.max(1, object:GetWidth()))
            SetRelativeScale(trackerSpace, scale)
            trackerSpace:SetSize(object:GetWidth(), height/scale)
            trackerSpace:ClearAllPoints()
            trackerSpace:SetPoint("TOPLEFT", UIParent, "CENTER", x/scale, y/scale)
            if object:GetParent() ~= trackerSpace then object:SetParent(trackerSpace) end
            Rescale(object, 1)
            Unanchor(object)
            Anchor(object, "TOPLEFT", trackerSpace, "TOPLEFT", 0, 0)
            object:SetHeight(height/scale)
        elseif object.UpdateHeight then
            -- Blizzard's container lists only as many quests as its own height allows.
            -- In its default place it derives that height from the right-hand managed
            -- container and its offset, which leaves it 20 pixels high here, so it shows
            -- nothing and hides itself. Anchor its top and bottom to the reserved space
            -- instead. Anchored height outlasts Blizzard's SetHeight, and on a shown
            -- tracker the size change reaches Blizzard's own update through the layout pass.
            -- Take it out of Blizzard's right-hand container for good. The container moved it
            -- back to the right whenever combat started or a target frame appeared, and it may
            -- only be moved back after combat. Edit Mode does the same for a dragged tracker.
            if object.BreakFromFrameManager then
                if not object.ignoreFramePositionManager then object:BreakFromFrameManager() end
                WeHavePhonesTouchDB.hud[name].detached = true
            end
            local scale = math.min(1, columnWidth/math.max(1, object:GetWidth()))
            SetRelativeScale(object, scale, object.SetScaleBase)
            local clearPoints = object.ClearAllPointsBase or object.ClearAllPoints
            local setPoint = object.SetPointBase or object.SetPoint
            x, y = x/scale, y/scale
            local starved = object:GetHeight() < height/scale-1
            clearPoints(object)
            -- Blizzard's managed container re-anchors it by its top alone after each
            -- update. The same explicit height then keeps its size, so the refit
            -- below moves it back without another update.
            object:SetHeight(height/scale)
            setPoint(object, "TOPLEFT", UIParent, "CENTER", x, y)
            setPoint(object, "BOTTOMLEFT", UIParent, "CENTER", x, y-height/scale)
            -- A new target frame makes the container shrink it to 20 pixels first.
            -- An update in that moment hides it, and a hidden frame gets no size
            -- change to update it again. Ask for one update once it has room. Quest
            -- item buttons belong to that update, so a combat refresh waits for its end.
            trackerStarved = (trackerStarved or starved) and not object:IsShown()
            if trackerStarved and not InCombatLockdown() and object.MarkDirty then
                trackerStarved = false
                object:MarkDirty()
            end
        else
            local scale = math.min(1, columnWidth/math.max(1, object:GetWidth()), height/math.max(1, object:GetHeight()))
            -- Retail Edit Mode wraps these methods with global layout callbacks.
            -- Those callbacks can refresh secret auras in this addon's tainted call.
            -- Its saved base methods perform geometry only, with engine protection intact.
            local clearPoints = retail and object.ClearAllPointsBase or object.ClearAllPoints
            local setPoint = retail and object.SetPointBase or object.SetPoint
            SetRelativeScale(object, scale, retail and object.SetScaleBase)
            clearPoints(object)
            setPoint(object, "TOPLEFT", UIParent, "CENTER", x/scale, y/scale)
        end
        if not trackerHooks[object] then
            -- Let Blizzard finish its right-frame layout before refitting.
            -- Reentering it from SetPoint can run stock aura work tainted.
            -- Forever's tracker update drops timers created from its Show,
            -- which left the queue closed for good. The next frame's OnUpdate does not.
            if not trackerQueue then
                trackerQueue = CreateFrame("Frame")
                trackerQueue:Hide()
                trackerQueue:SetScript("OnUpdate", function(self)
                    self:Hide()
                    PositionTracker()
                end)
            end
            -- Retail's managed container moves the tracker with SetPointBase.
            for _, method in ipairs({"SetPoint", "SetPointBase", "SetSize", "SetHeight", "SetWidth", "Show"}) do
                if object[method] then hooksecurefunc(object, method, function()
                    if not positioningTracker then trackerQueue:Show() end
                end) end
            end
            trackerHooks[object] = true
        end
    end)
    positioningTracker = false
    if not ok then geterrorhandler()(problem) end
end

-- Retail spans its button frame over the chat's full height, with the channel and
-- voice buttons hanging from the top and the menu at the bottom. The social and
-- text to speech buttons stack in ChatAlertFrame above it. Several of these are
-- UIParent children, so scaling the button frame alone leaves them full size.
-- Stack the whole column beside the rows and tabs at one shared scale.
local RETAIL_CHAT_STACK = {"ChatFrameChannelButton", "ChatFrameToggleVoiceDeafenButton", "ChatFrameToggleVoiceMuteButton"}
local RETAIL_CHAT_ALERTS = {"QuickJoinToastButton", "TextToSpeechButtonFrame"}
local retailChatHooks = {}
local function FitRetailChatButtons()
    local frame = ChatFrame1ButtonFrame
    local function Shown(name) local object = _G[name] return object and object:IsShown() and object end
    local stack = 2
    for _, name in ipairs(RETAIL_CHAT_STACK) do
        local object = Shown(name)
        if object then stack = stack+object:GetHeight()+2 end
    end
    if ChatFrameMenuButton and ChatFrameMenuButton:IsShown() then stack = stack+ChatFrameMenuButton:GetHeight() end
    -- ChatAlertFrame sits 27 units above the button frame and grows upward.
    local alerts = 0
    for _, name in ipairs(RETAIL_CHAT_ALERTS) do
        local object = Shown(name)
        if object then alerts = alerts+object:GetHeight()+2 end
    end
    if alerts > 0 then alerts = alerts+27 end
    local column = ChatFrame1:GetHeight()+32
    local scale = math.min(1, column/math.max(1, stack+alerts))
    RememberHud("ChatFrame1ButtonFrame")
    SetRelativeScale(frame, scale)
    Unanchor(frame)
    -- The column's top meets the tab row. Its left edge stays clear of the chat background.
    Anchor(frame, "TOPRIGHT", ChatFrame1, "TOPLEFT", -5/scale, 32/scale-alerts)
    frame:SetHeight(stack)
    for _, name in ipairs({"ChatAlertFrame", "ChatFrameToggleVoiceDeafenButton", "ChatFrameToggleVoiceMuteButton",
        unpack(RETAIL_CHAT_ALERTS)}) do
        local object = _G[name]
        if object then
            RememberHud(name)
            SetRelativeScale(object, scale)
        end
    end
    -- Voice, text to speech and button side changes show or move these after login.
    for _, name in ipairs({"ChatFrameToggleVoiceDeafenButton", "ChatFrameToggleVoiceMuteButton", unpack(RETAIL_CHAT_ALERTS)}) do
        local object = _G[name]
        if object and not retailChatHooks[object] then
            object:HookScript("OnShow", QueueHud)
            object:HookScript("OnHide", QueueHud)
            retailChatHooks[object] = true
        end
    end
    if not retailChatHooks.side and FCF_SetButtonSide then
        hooksecurefunc("FCF_SetButtonSide", QueueHud)
        retailChatHooks.side = true
    end
end

-- The stock chat buttons rise from the chat's bottom edge. Fit them beside its rows and tabs.
FitChatButtons = function()
    if not ChatFrame1ButtonFrame or ChatFrame1ButtonFrame:IsProtected() then return end
    if retail then FitRetailChatButtons() return end
    RememberHud("ChatFrame1ButtonFrame")
    local fit = (ChatFrame1:GetHeight()+32)/math.max(1, ChatFrame1ButtonFrame:GetHeight())
    if fit < 1 then SetRelativeScale(ChatFrame1ButtonFrame, fit)
    else Rescale(ChatFrame1ButtonFrame, WeHavePhonesTouchDB.hud.ChatFrame1ButtonFrame.scale) end
end

SetChatLarge = function(large)
    if not large and activeChatEdit then
        -- Collapsing ends text focus before the input returns behind movement.
        if ChatFrameUtil and ChatFrameUtil.DeactivateChat then ChatFrameUtil.DeactivateChat(activeChatEdit)
        elseif ChatEdit_DeactivateChat then ChatEdit_DeactivateChat(activeChatEdit) end
    end
    chatLarge = large
    PositionChat()
    FitChatButtons()
end

local function CreateChatSize()
    if chatSize or not ChatFrame1 then return end
    -- Docked tabs such as the combat log hide ChatFrame1. Keep the key on UIParent.
    chatSize = CreateFrame("Button", "WeHavePhonesTouchChatSize", UIParent)
    chatSize:SetSize(24, 24)
    -- A small icon with a finger-sized touch area around it.
    chatSize:SetHitRectInsets(-10, -10, -10, -10)
    chatSize:SetPoint("TOPLEFT", ChatFrame1, "TOPRIGHT", 6, 0)
    local face = chatSize:CreateTexture(nil, "BACKGROUND")
    face:SetAllPoints()
    face:SetColorTexture(.035, .086, .157, .55)
    chatSize:SetHighlightTexture(WHITE)
    chatSize:GetHighlightTexture():SetVertexColor(.55, .77, .97, .22)
    if chatSize.CreateLine then
        chatSize.lines = {}
        for i = 1, #CHAT_ICONS.out do
            local line = chatSize:CreateLine(nil, "OVERLAY")
            line:SetThickness(2)
            line:SetColorTexture(.93, .96, 1, .9)
            chatSize.lines[i] = line
        end
    end
    chatSize:SetScript("OnClick", function()
        collapseAfterTyping = false
        SetChatLarge(not chatLarge)
    end)
end

local function PlaceHud()
    PositionTopHud()
    PositionAuras()
    PositionParty()
    local castName = PlayerCastingBarFrame and "PlayerCastingBarFrame" or "CastingBarFrame"
    local castBar = _G[castName]
    if castBar and not addon.EditModeOwns(castName) then
        RememberHud(castName)
        -- The bottom frame manager can move the bar again when casting starts.
        if castBar.BreakFromFrameManager and castBar:IsInitialized() and not castBar.ignoreFramePositionManager then
            castBar:BreakFromFrameManager()
            WeHavePhonesTouchDB.hud[castName].detached = true
        end
        -- Leave space for the cast name below the bar.
        local scale = RelativeScale(castBar)
        local bottom = frame.extraBarTop and frame.extraBarTop/scale+14 or UIParent:GetHeight()*.30/scale
        Unanchor(castBar)
        Anchor(castBar, "BOTTOM", UIParent, "BOTTOM", 0, bottom)
    end
    if ChatFrame1ButtonFrame then
        FitChatButtons()
        if not chatButtonsHooked and ChatFrame1ButtonFrame.Layout then
            hooksecurefunc(ChatFrame1ButtonFrame, "Layout", QueueHud)
            chatButtonsHooked = true
        end
    end
    PositionClassBars()
    PositionTracker()
    for _, name in ipairs({"MicroMenuContainer", "MicroMenu", "BagsBar", "MicroButtonAndBagsBar", "MainMenuBarPerformanceBarFrame",
        "MainActionBar.ActionBarPageNumber", "MainActionBar.EndCaps", "MainActionBar.BorderArt"}) do RememberHud(name, true) end
    local mainStatusOwned = addon.EditModeOwns("MainStatusTrackingBarContainer", "StatusTrackingBarManager")
    local secondaryStatusOwned = addon.EditModeOwns("SecondaryStatusTrackingBarContainer", "StatusTrackingBarManager")
    if StatusTrackingBarManager and not mainStatusOwned and not secondaryStatusOwned then
        RememberHud("StatusTrackingBarManager")
        local scale = math.min(.35, LayoutWidth()/math.max(1, StatusTrackingBarManager:GetWidth()))
        SetRelativeScale(StatusTrackingBarManager, scale)
        Unanchor(StatusTrackingBarManager)
        Anchor(StatusTrackingBarManager, "BOTTOM", UIParent, "BOTTOM", 0, 1/scale)
    end
    -- Forever's swing timers keep a desktop width above the action bar. Shrink them where
    -- Blizzard stacks them, and again whenever Edit Mode sizes them.
    for _, name in ipairs({"SwingTimerMainHandFrame", "SwingTimerOffHandFrame", "SwingTimerRangedFrame"}) do
        local object = _G[name]
        if object and not addon.EditModeOwns(name) then
            RememberHud(name)
            HookTop(object)
            SetRelativeScale(object, math.min(.5, LayoutWidth()*SWING_WIDTH/math.max(1, object:GetWidth())))
        end
    end
end

PositionHud = function()
    if not enabled or not SupportedLayout() or InCombatLockdown() or positioningHud then return end
    positioningHud = true
    -- Report an error, but never leave the guard set: that would stop every later layout.
    local ok, problem = pcall(PlaceHud)
    positioningHud = false
    if not ok then geterrorhandler()(problem) end
end

-- Vehicles, possession and override bars put their own actions on the stock main bar.
-- The wheel steps aside for them, and the stock grid returns until they end.
local WHEEL_SPECIAL = (retail or (WOW_PROJECT_MISTS_CLASSIC and WOW_PROJECT_ID == WOW_PROJECT_MISTS_CLASSIC))
    and "[vehicleui][possessbar][overridebar]" or "[bonusbar:5]"
local wheel, wheelLayout

DefaultWheelHub = function()
    -- The hub, from the bottom left in UIParent units, and the wheel's unit: the game's height
    -- times the control size. Every wheel and stance distance is a fraction of it. Below a 5:4
    -- aspect ratio the wheel shrinks with the game's width, so on nearly square tablets it stays
    -- clear of the stick and of Target, Use and Jump. Keep in step with MobileTouchLayout.Wheel.
    -- (No helper function: the main chunk is at Lua's 200-local limit.)
    local width, height = UIParent:GetWidth(), UIParent:GetHeight()
    local narrow = math.min(1, width/height/1.25)
    local unit = height*controlScale*narrow
    -- On Windows the app's thumb keys are 48 dp at its density. By default (0) that treats the
    -- game's height as a phone's, where the keys reach their cap and the wheel keeps its size. A
    -- density set by hand can make the keys smaller, and the wheel then shrinks until its slots
    -- match them. Android leaves the density out. Keep in step with TouchLayout::wheelSize.
    local density = tonumber(addon.density)
    local pixelWidth, pixelHeight
    if density and GetPhysicalScreenSize then pixelWidth, pixelHeight = GetPhysicalScreenSize() end
    if (tonumber(pixelWidth) or 0) > 0 and (tonumber(pixelHeight) or 0) > 0 then
        if density <= 0 then density = math.max(1, pixelHeight/411) end
        local thumb = math.min(48*density, pixelHeight*.115, pixelWidth*.095)
        unit = unit*math.min(1, thumb/(WHEEL_SLOT*pixelHeight*narrow))
    end
    local right = math.min((width+LayoutWidth())/2, width*WHEEL_RIGHT-unit*WHEEL_GAP)
    return right-WHEEL_HUB_X*unit, WHEEL_HUB_Y*unit, unit
end

local function WheelHub()
    local x, y = wheelLayout.x, wheelLayout.y
    if type(x) ~= "number" or type(y) ~= "number" or not (x >= 0 and x <= 1 and y >= 0 and y <= 1) then
        return DefaultWheelHub()
    end
    -- The app stores the hub relative to the top left. Keep the whole swipe area on-screen.
    local width, height = UIParent:GetWidth(), UIParent:GetHeight()
    -- The same unit as DefaultWheelHub.
    local unit = select(3, DefaultWheelHub())
    return math.max(WHEEL_REACH*unit, math.min(width-WHEEL_HUB_X*unit, x*width)),
        math.max(WHEEL_HUB_Y*unit, math.min(height-WHEEL_REACH*unit, (1-y)*height)), unit
end

WheelWanted = function()
    return enabled and wheelOn
end

local function ShowRing(ring)
    ring = math.max(1, math.min(WHEEL_RINGS, tonumber(ring) or 1))
    WeHavePhonesTouchDB.wheelRing = ring
    if not wheel then return end
    wheel.hub:SetText(tostring(ring))
end

-- Secure ring changes, so a swipe works in combat. Shift-F10 and Shift-F11 click these.
local RING_SNIPPET = [=[
    if down or button ~= "LeftButton" then return end
    local wheel = self:GetFrameRef("wheel")
    local ring = (wheel:GetAttribute("ring") or 1) + %d
    if ring > %d then ring = 1 elseif ring < 1 then ring = %d end
    wheel:SetAttribute("ring", ring)
]=]

local function RingButton(button, step)
    button:RegisterForClicks("AnyUp", "AnyDown")
    -- The global, because a second template's OnLoad can replace the one that adds the method.
    SecureHandlerSetFrameRef(button, "wheel", wheel)
    button:SetAttribute("_onclick", RING_SNIPPET:format(step, WHEEL_RINGS, WHEEL_RINGS))
    return button
end

-- A rounded rectangle from three strips and four quarter discs that never overlap, so a
-- translucent fill stays even. WoW has no rounded texture, but every edition has the round
-- portrait mask. Each piece takes its own share of a vertical gradient, so together they
-- shade like one shape.
local DISC = "Interface\\CharacterFrame\\TempPortraitAlphaMask"
local function RoundedRect(parent, level, inset, bottomInset, radius, height)
    local pieces = {}
    local top, bottom = inset, height-bottomInset
    local function Piece(texture, from, to, ...)
        local piece = parent:CreateTexture(nil, "BACKGROUND", nil, level)
        piece:SetTexture(texture)
        for _, point in ipairs({...}) do piece:SetPoint(unpack(point)) end
        pieces[#pieces+1] = {piece, (from-top)/(bottom-top), (to-top)/(bottom-top)}
        return piece
    end
    Piece(WHITE, top, bottom, {"TOPLEFT", inset+radius, -inset}, {"BOTTOMRIGHT", -inset-radius, bottomInset})
    Piece(WHITE, top+radius, bottom-radius, {"TOPLEFT", inset, -inset-radius}, {"BOTTOMRIGHT", parent, "BOTTOMLEFT", inset+radius, bottomInset+radius})
    Piece(WHITE, top+radius, bottom-radius, {"TOPRIGHT", -inset, -inset-radius}, {"BOTTOMLEFT", parent, "BOTTOMRIGHT", -inset-radius, bottomInset+radius})
    for _, corner in ipairs({{"TOPLEFT", inset, -inset, 0, .5, 0, .5}, {"TOPRIGHT", -inset, -inset, .5, 1, 0, .5},
        {"BOTTOMLEFT", inset, bottomInset, 0, .5, .5, 1}, {"BOTTOMRIGHT", -inset, bottomInset, .5, 1, .5, 1}}) do
        local upper = corner[1]:find("TOP")
        local piece = Piece(DISC, upper and top or bottom-radius, upper and top+radius or bottom, {corner[1], corner[2], corner[3]})
        piece:SetSize(radius, radius)
        piece:SetTexCoord(corner[4], corner[5], corner[6], corner[7])
    end
    -- Colors are {r, g, b, a} at the top and the bottom.
    return function(high, low)
        for _, entry in ipairs(pieces) do
            local piece, from, to = entry[1], entry[2], entry[3]
            local function At(f)
                local c = {}
                for i = 1, 4 do c[i] = high[i]+(low[i]-high[i])*f end
                return c
            end
            local upper, lower = At(from), At(to)
            if piece.SetGradient and CreateColor then
                piece:SetGradient("VERTICAL", CreateColor(unpack(lower)), CreateColor(unpack(upper)))
            else piece:SetVertexColor(unpack(At((from+to)/2))) end
        end
    end
end

-- A copy of the native Map key: the same corner, lip, outline, navy face and silver text,
-- with only the ring number on it. Colors match MobileTouchControlsView.
local HUB_SIZE = 64
local HUB_LIP, HUB_EDGE, HUB_RADIUS = HUB_SIZE*.06, HUB_SIZE*.045, HUB_SIZE*.24
local HUB_COLORS = {
    lip = {.024, .086, .176, .8},
    key = {{.090, .247, .420, .85}, {.039, .141, .282, .85}, {.435, .651, .859, .8}},
    pressed = {{.133, .447, .729, .95}, {.063, .349, .686, .95}, {.459, .741, .957, 1}},
}
local function CreateWheelHub()
    local hub = CreateFrame("Button", "WeHavePhonesTouchWheelHub", wheel, "SecureHandlerClickTemplate")
    hub:SetSize(HUB_SIZE, HUB_SIZE)
    local lip = HUB_COLORS.lip
    RoundedRect(hub, 1, 0, 0, HUB_RADIUS, HUB_SIZE)(lip, lip)
    local edge = RoundedRect(hub, 2, 0, HUB_LIP, HUB_RADIUS, HUB_SIZE)
    local face = RoundedRect(hub, 3, HUB_EDGE, HUB_LIP+HUB_EDGE, HUB_RADIUS-HUB_EDGE, HUB_SIZE)
    local number = hub:CreateFontString(nil, "OVERLAY", "GameFontHighlight")
    local function Paint(pressed)
        local colors = pressed and HUB_COLORS.pressed or HUB_COLORS.key
        edge(colors[3], colors[3])
        face(colors[1], colors[2])
        number:SetTextColor(pressed and 1 or .937, pressed and 1 or .957, pressed and 1 or .973)
    end
    -- Arial Narrow is the closest stock sans to the native keys' Roboto.
    number:SetFont("Fonts\\ARIALN.TTF", HUB_SIZE*.46, "")
    -- Centered on the face, above the lip.
    number:SetPoint("CENTER", 0, HUB_LIP/2)
    hub:SetFontString(number)
    hub:SetText("1")
    Paint(false)
    hub:HookScript("OnMouseDown", function() Paint(true) end)
    hub:HookScript("OnMouseUp", function() Paint(false) end)
    return hub
end

local function CreateWheel()
    if wheel then return end
    wheel = CreateFrame("Frame", "WeHavePhonesTouchWheel", UIParent, "SecureHandlerAttributeTemplate")
    wheel:SetSize(1, 1)
    wheel:SetPoint("BOTTOMLEFT")
    wheel.slots = {}
    local function Slot(name, parent, action)
        -- Blizzard's own action button, so icons, cooldowns, charges, range and casting work as on the stock bars.
        local slot = CreateFrame("CheckButton", name, parent, "ActionBarButtonTemplate")
        slot:SetAttribute("type", "action")
        slot:SetAttribute("action", action)
        slot:SetAttribute("showgrid", 1)
        slot:SetAttribute("type2", "")
        slot:RegisterForClicks("LeftButtonUp", "LeftButtonDown")
        HookActionButton(slot)
        return slot
    end
    for i = 1, WHEEL_SLOTS do
        local slot = Slot("WeHavePhonesTouchWheelSlot" .. i, wheel, WHEEL_FIRST+i-1)
        SecureHandlerSetFrameRef(wheel, "slot" .. i, slot)
        wheel.slots[i] = slot
    end
    -- The extra action bar, an option of the wheel: Action Bar 2 (slots 61 to 72) at the bottom
    -- middle. It belongs to the wheel, so it hides with it for vehicles and possession.
    wheel.bar = CreateFrame("Frame", "WeHavePhonesTouchExtraBar", wheel)
    wheel.bar:SetSize(1, 1)
    wheel.bar:SetPoint("BOTTOMLEFT", UIParent)
    wheel.bar.slots = {}
    for i = 1, 12 do wheel.bar.slots[i] = Slot("WeHavePhonesTouchExtraSlot" .. i, wheel.bar, 60+i) end
    -- Ring 1 changes with the stance or form, as the stock main bar does, to its own page for
    -- that stance on Action Bars 3 to 5 (see WHEEL_PAGES). The other rings stay the same.
    wheel:SetAttribute("_onattributechanged", ([=[
        if name == "state-page" then name, value = "ring", self:GetAttribute("ring") or 1 end
        if name ~= "ring" then return end
        local page = tonumber(self:GetAttribute("state-page")) or 0
        local first = %d + (value-1)*%d
        for i = 1, %d do
            local action = first + i
            if value == 1 and page > 0 then
                local bar, slot = page, i
                if page == 4 then bar, slot = (i-1 - (i-1)%%3)/3 + 1, 9 + (i-1)%%3 + 1 end
                action = (bar == 1 and 48 or bar == 2 and 24 or 36) + slot
            end
            self:GetFrameRef("slot" .. i):SetAttribute("action", action)
        end
    ]=]):format(WHEEL_FIRST-1, WHEEL_SLOTS, WHEEL_SLOTS))
    RegisterStateDriver(wheel, "page", WHEEL_PAGES)
    -- Ring rules from an earlier test build. Stances now page Ring 1 instead.
    WeHavePhonesTouchDB.wheelFollow = nil
    wheel:HookScript("OnAttributeChanged", function(_, name, value) if name == "ring" then ShowRing(value) end end)
    -- The hub shows the ring and changes to the next one when tapped.
    wheel.hub = RingButton(CreateWheelHub(), 1)
    RingButton(CreateFrame("Button", "WeHavePhonesTouchWheelNext", UIParent, "SecureHandlerClickTemplate"), 1)
    RingButton(CreateFrame("Button", "WeHavePhonesTouchWheelPrevious", UIParent, "SecureHandlerClickTemplate"), -1)
    wheel:SetAttribute("ring", math.max(1, math.min(WHEEL_RINGS, tonumber(WeHavePhonesTouchDB.wheelRing) or 1)))
    ShowRing(wheel:GetAttribute("ring"))
end

local function PlaceWheel()
    local hubX, hubY, wheelUnit = WheelHub()
    -- Fit the extra bar even when hidden, so the cast bar has the same clearance either way.
    local width, height = UIParent:GetWidth(), UIParent:GetHeight()
    local _, bottom, unit = DefaultWheelHub()
    local left, right = width*.28, hubX-(WHEEL_OUTER+WHEEL_SLOT*.6)*wheelUnit
    -- Keep the compact chat clearance while the player has chat open for typing.
    if not chatLarge then
        local chat = ChatFrame1
        local chatBottom = chat and chat:IsShown() and chat:GetBottom()
        local chatRight = chatBottom and chat:GetRight()
        local scale = chatRight and RelativeScale(chat)
        frame.extraBarChatRight = scale and chatBottom*scale < height*.35 and chatRight*scale/width or nil
    end
    if frame.extraBarChatRight then
        left = math.max(left, frame.extraBarChatRight*width+WHEEL_SLOT*unit*.15)
    end
    local size, columns = 0, 12
    for _, fit in ipairs({12, 6, 4}) do
        -- Use the largest slots that fit below the camera, in one, two or three rows.
        local fitted = math.min(WHEEL_SLOT*unit, (right-left)/fit/1.1, (height*.27-bottom)/((12/fit-1)*1.1+.5))
        if fitted > size*1.05 then size, columns = fitted, fit end
    end
    local pitch, rows = size*1.1, 12/columns
    frame.extraBarTop = size >= WHEEL_SLOT*unit*.5 and bottom+(rows-1)*pitch+size/2 or nil
    if not WheelWanted() then return end

    -- Retail's main bar takes the mouse over its whole area, above a new UIParent child. Stack
    -- the wheel with the stock action buttons, so windows cover it as they cover those.
    local level = 1
    for _, name in ipairs({"MainActionBar", "MainMenuBar", "ActionButton1"}) do
        local object = _G[name]
        if object and object.GetFrameLevel then level = math.max(level, object:GetFrameLevel()+1) end
    end
    if wheel:GetFrameLevel() < level then wheel:SetFrameLevel(level) end
    local wheelSize = WHEEL_SLOT*wheelUnit
    for i, slot in ipairs(wheel.slots) do
        local radius, angle = (i <= 4 and WHEEL_INNER or WHEEL_OUTER)*wheelUnit, math.rad(WHEEL_ANGLES[i])
        local scale = wheelSize/math.max(1, slot:GetWidth())
        SetRelativeScale(slot, scale)
        slot:ClearAllPoints()
        slot:SetPoint("CENTER", UIParent, "BOTTOMLEFT",
            (hubX+radius*math.cos(angle))/scale, (hubY+radius*math.sin(angle))/scale)
    end
    -- The key sits up the middle of the arcs, close to the inner slots. Swipes still turn
    -- around the wheel's own center.
    local hubScale = WHEEL_HUB*wheelUnit/HUB_SIZE
    SetRelativeScale(wheel.hub, hubScale)
    wheel.hub:ClearAllPoints()
    wheel.hub:SetPoint("CENTER", UIParent, "BOTTOMLEFT", (hubX+WHEEL_KEY_X*wheelUnit)/hubScale, (hubY+WHEEL_KEY_Y*wheelUnit)/hubScale)
    local bar = wheel.bar
    bar:Hide()
    if not addon.extraBar or not frame.extraBarTop then return end
    bar:Show()
    local first = (left+right)/2-(columns-1)*pitch/2
    for i, slot in ipairs(bar.slots) do
        local scale = size/math.max(1, slot:GetWidth())
        SetRelativeScale(slot, scale)
        slot:ClearAllPoints()
        local column, row = (i-1)%columns, math.floor((i-1)/columns)
        slot:SetPoint("CENTER", UIParent, "BOTTOMLEFT", (first+column*pitch)/scale, (bottom+(rows-1-row)*pitch)/scale)
    end
end

-- The app places the guest pointer at the requested hub and releases the move chord.
local function SetWheelPosition(reset)
    if reset then
        wheelLayout.x, wheelLayout.y = nil, nil
    else
        local x, y = GetCursorPosition()
        local scale = UIParent:GetEffectiveScale()
        wheelLayout.x = math.max(0, math.min(1, x/(UIParent:GetWidth()*scale)))
        wheelLayout.y = math.max(0, math.min(1, 1-y/(UIParent:GetHeight()*scale)))
    end
    if InCombatLockdown() then Notice("The action wheel moves after combat.") return end
    PlaceWheel()
    PositionHud()
end

-- Retail's main bar draws dividers between its visible buttons and keeps them when a state
-- driver hides the buttons. Fade them while the wheel is on. Calling the bar's own update
-- from here would taint it.
local dividersHooked
local function FadeDividers()
    local bar = MainActionBar
    if not bar then return end
    local alpha = WheelWanted() and 0 or 1
    for _, pool in ipairs({bar.HorizontalDividersPool, bar.VerticalDividersPool}) do
        if pool then for divider in pool:EnumerateActive() do divider:SetAlpha(alpha) end end
    end
end

-- Show the wheel and hand the stock grid to vehicles and possession, or return the grid.
local function ApplyWheel()
    if InCombatLockdown() then return end
    local wanted = WheelWanted()
    -- A PC that shows Action Bars 6 to 8 keeps them. They would repeat the wheel here.
    local db = WeHavePhonesTouchDB
    for _, name in ipairs({"MultiBar5", "MultiBar6", "MultiBar7"}) do
        local object = _G[name]
        if object and wanted then RememberHud(name, "park")
        elseif object and db.hud and db.hud[name] then
            if db.hud[name].parent then object:SetParent(HudObject(db.hud[name].parent) or UIParent) end
            Reveal(object, db.hud[name].shown)
            db.hud[name] = nil
        end
    end
    if wanted then CreateWheel() end
    PlaceWheel()
    if not wheel then return end
    local stock = {pager}
    for i = 1, 12 do stock[#stock+1] = _G["ActionButton" .. i] end
    for _, object in ipairs(stock) do
        if wanted then RegisterStateDriver(object, "visibility", WHEEL_SPECIAL .. " show; hide")
        else UnregisterStateDriver(object, "visibility") object:Show() end
    end
    if MainActionBar and MainActionBar.UpdateDividers and not dividersHooked then
        hooksecurefunc(MainActionBar, "UpdateDividers", FadeDividers)
        dividersHooked = true
    end
    FadeDividers()
    if wanted then
        RegisterStateDriver(wheel, "visibility", WHEEL_SPECIAL .. " hide; show")
    else
        UnregisterStateDriver(wheel, "visibility")
        wheel:Hide()
    end
end

local function SetWheel(on)
    wheelOn, wheelLayout.shown = on, on
    if InCombatLockdown() then Notice("The action wheel changes after combat.") return end
    Layout()
end

Layout = function()
    if not enabled or InCombatLockdown() then return end
    if not SupportedLayout() then return end
    RememberHud("MultiBarBottomLeft", "park")
    RememberHud("MultiBarBottomRight", "park")
    local halfWidth, halfHeight = LayoutWidth()/2, UIParent:GetHeight()/2
    local compact = UIParent:GetWidth()/UIParent:GetHeight()<COMPACT
    local fit = ActionFit()
    local columns = CompactColumns()
    for i = 1, 12 do
        local button = _G["ActionButton" .. i]
        if button then
            -- Retail and Classic use different stock button sizes. Keep the same
            -- physical action rectangles and native gesture exclusions for both.
            local actionScale = ACTION_SCALE*fit*36/math.max(1, button:GetWidth(), button:GetHeight())
            SetRelativeScale(button, actionScale)
            button:ClearAllPoints()
            -- Compensate local button scale so anchors stay in UIParent units.
            if compact then
                button:SetPoint("BOTTOMLEFT", UIParent, "CENTER",
                    (UIParent:GetWidth()*.36+(-(columns==3 and 166 or 228)+((i-1)%columns)*54)*fit)/actionScale,
                    ((64+(math.ceil(12/columns)-1-math.floor((i-1)/columns))*54)*fit-halfHeight)/actionScale)
            elseif i <= 8 then
                button:SetPoint("BOTTOMLEFT", UIParent, "CENTER",
                    (halfWidth+(-228+((i-1)%4)*54)*fit)/actionScale,
                    ((64+(1-math.floor((i-1)/4))*54)*fit-halfHeight)/actionScale)
            else
                button:SetPoint("BOTTOMLEFT", UIParent, "CENTER",
                    (-108+(i-9)*54)*fit/actionScale, (64*fit-halfHeight)/actionScale)
            end
            button:SetAttribute("showgrid", 1)
            button:SetAttribute("type2", "")
            button:RegisterForClicks("LeftButtonUp", "LeftButtonDown")
            button:Show()
            HookActionButton(button)
        end
    end
    CreatePager()
    local pagerScale = compact and .8*fit or fit
    SetRelativeScale(pager, pagerScale)
    pager:ClearAllPoints()
    if compact then
        pager:SetPoint("BOTTOMLEFT", UIParent, "CENTER", (-halfWidth+16)/pagerScale, (12-halfHeight)/pagerScale)
    else pager:SetPoint("BOTTOMLEFT", UIParent, "CENTER", -240, (64*fit-halfHeight)/fit) end
    UpdatePager()
    for _, name in ipairs({"MainMenuBarTexture0", "MainMenuBarTexture1", "MainMenuBarTexture2",
        "MainMenuBarTexture3", "MainMenuBarLeftEndCap", "MainMenuBarRightEndCap"}) do
        if _G[name] then _G[name]:SetAlpha(0) end
    end
    CreateChatSize()
    PositionChat()
    ApplyWheel()
    if not tooltipHooked and GameTooltip_SetDefaultAnchor then
        hooksecurefunc("GameTooltip_SetDefaultAnchor", PositionDefaultTooltip)
        if SetItemRef then hooksecurefunc("SetItemRef", HideChatLinkHover) end
        -- A tap leaves the pointer where it touched the world. Whatever later walks under it
        -- there would show its tooltip without a touch. The tapped unit keeps its own.
        local function HideWalkUnderTooltip(tooltip)
            if not enabled or tooltip ~= GameTooltip or not frame.tapX or tooltip:GetOwner() ~= UIParent then return end
            local x, y = GetCursorPosition()
            if x ~= frame.tapX or y ~= frame.tapY then frame.tapX = nil return end
            -- Restricted units can make their GUID secret. Leave their tooltips alone.
            local ok, same = pcall(function() return UnitGUID("mouseover") == frame.tapUnit end)
            if not ok or same then return end
            -- WoW finds the unit under a tap only after the button is released, so the first
            -- unit tooltip right after the tap belongs to the tapped unit.
            if not frame.tapUnit and GetTime() - frame.tapAt < .25 then
                frame.tapUnit = UnitGUID("mouseover")
                return
            end
            tooltip:Hide()
        end
        if TooltipDataProcessor and Enum and Enum.TooltipDataType then
            TooltipDataProcessor.AddTooltipPostCall(Enum.TooltipDataType.Unit, HideWalkUnderTooltip)
        elseif GameTooltip:HasScript("OnTooltipSetUnit") then
            GameTooltip:HookScript("OnTooltipSetUnit", HideWalkUnderTooltip)
        end
        -- Classic Era 1.15 calls ChatFrameUtil directly. ChatEdit_* are only deprecated aliases there.
        if ChatFrameUtil and ChatFrameUtil.ActivateChat then
            hooksecurefunc(ChatFrameUtil, "ActivateChat", RaiseEditBox)
            hooksecurefunc(ChatFrameUtil, "DeactivateChat", LowerEditBox)
        elseif ChatEdit_ActivateChat then
            hooksecurefunc("ChatEdit_ActivateChat", RaiseEditBox)
            hooksecurefunc("ChatEdit_DeactivateChat", LowerEditBox)
        end
        tooltipHooked = true
    end
    PositionHud()
    if not hudHooked and UIParent_ManageFramePositions then
        hooksecurefunc("UIParent_ManageFramePositions", PositionHud)
        hudHooked = true
    end
    WatchWorkspace()
    QueueWorkspace()
    if not chatHooked and ChatFrame1 then
        -- Panel and layout updates can move chat again after login. Reapply only
        -- when its anchor changes, without editing the player's saved layout.
        for _, method in ipairs({"SetPoint", "SetSize", "SetHeight", "SetWidth"}) do
            hooksecurefunc(ChatFrame1, method, function()
                -- A drag in Edit Mode sets the new point before Edit Mode records chat as moved.
                -- Look a frame later, so the touch layout does not take the place back.
                if EditModeManagerFrame and EditModeManagerFrame:IsShown() then C_Timer.After(0, PositionChat)
                else PositionChat() end
            end)
        end
        chatHooked = true
    end
end

local function Apply()
    if InCombatLockdown() then return end
    WeHavePhonesTouchDB = WeHavePhonesTouchDB or {}
    local db = WeHavePhonesTouchDB
    local account = CVars.Journal(db)
    if enabled then
        if not applied then
            applied = true
            -- Keep edits through a UI reload or character switch. The app is authoritative on a new launch.
            WeHavePhonesTouchWheelLayout = WeHavePhonesTouchWheelLayout or {}
            wheelLayout = WeHavePhonesTouchWheelLayout
            if wheelLayout.launch ~= addon.wheelLaunch then
                wheelLayout.launch, wheelLayout.x, wheelLayout.y = addon.wheelLaunch, addon.wheelX, addon.wheelY
                wheelLayout.shown, wheelLayout.extraBar = nil, nil
            end
            if wheelLayout.shown ~= nil then wheelOn = wheelLayout.shown end
            if wheelLayout.extraBar ~= nil then addon.extraBar = wheelLayout.extraBar end
            if account.rootScale == nil then account.rootScale = UIParent:GetScale() end
            -- The app's size reaches every character once. Later in-game choices survive a reload.
            if addon.scale and db.modeScale ~= addon.scale then db.touchScale, db.modeScale = addon.scale, addon.scale end
            -- The app turns GamePadEnable and InputDeviceInterfaceStyle off in
            -- Config.wtf before launch and restores them, so the game starts without
            -- Forever's gamepad UI. Saving them here would restore the off values.
            CVars.Save("useUiScale")
            CVars.Save("uiScale")
            for _, name in ipairs({"SoftTargetInteract", "SoftTargetInteractArc", "SoftTargetIconInteract",
                    "lootUnderMouse", "alwaysCompareItems", "nameplateShowEnemies"}) do
                CVars.SavePreference(name)
            end
            if not retail and SupportedLayout() and GetActionBarToggles then
                local toggles = {GetActionBarToggles()}
                for i = 1, 7 do toggles[i] = toggles[i] == true or toggles[i] == 1 end
                if not db.actionBars then
                    db.actionBars = {}
                    for i = 1, 7 do db.actionBars[i] = toggles[i] and true or false end
                end
                toggles[1], toggles[2] = false, false
                SetActionBarToggles(unpack(toggles))
            end
            for key, action in pairs(bindings) do SetOverrideBinding(frame, true, key, action) end
            -- Touch menu entries without a stock binding. Each runs once, when its chord is released.
            -- No Alt chords: Windows reads Alt with F4 as closing the game window.
            -- Ctrl-F9 and Ctrl-F10 are stance keys no class has. Shift-F10 and F11 belong to the wheel.
            for key, action in pairs({["SHIFT-F1"] = function()
                    if InCombatLockdown() then Notice("Macros can be opened after combat.") else ShowMacroFrame() end
                end, ["SHIFT-F2"] = function() ToggleHelpFrame() end, ["SHIFT-F3"] = Undo,
                ["SHIFT-F4"] = function() SetTouchScale(1.25) end, ["SHIFT-F5"] = function() SetTouchScale(1.5) end,
                ["SHIFT-F6"] = function() SetTouchScale(1.75) end, ["CTRL-F9"] = function() SetTouchScale(.75) end,
                ["CTRL-F10"] = function() SetTouchScale(.9) end, ["SHIFT-F12"] = function() SetTouchScale(1.1) end,
                ["CTRL-SHIFT-END"] = function() SetWheelPosition(false) end,
                ["CTRL-SHIFT-DELETE"] = function() SetWheelPosition(true) end,
                ["SHIFT-F8"] = function() SetActionTooltips(true) end,
                ["SHIFT-F9"] = function() SetActionTooltips(false) end,
                -- The extra action bar: Ctrl-Shift-Page Up shows it with the wheel, Page Down hides it.
                ["CTRL-SHIFT-PAGEUP"] = function()
                    addon.extraBar, wheelLayout.extraBar = true, true
                    if InCombatLockdown() then Notice("The extra action bar changes after combat.") end
                    Layout()
                    if wheel and WheelWanted() and not InCombatLockdown() and not wheel.bar:IsShown() then
                        Notice("This screen has no room for the extra action bar.")
                    end
                end,
                ["CTRL-SHIFT-PAGEDOWN"] = function()
                    addon.extraBar, wheelLayout.extraBar = false, false
                    if InCombatLockdown() then Notice("The extra action bar changes after combat.") end
                    Layout()
                end}) do
                local name = "WeHavePhonesTouchMenu" .. key:gsub("%-", "")
                local trigger = _G[name] or CreateFrame("Button", name, UIParent)
                trigger:RegisterForClicks("AnyUp", "AnyDown")
                trigger:SetSize(1, 1)
                trigger:SetPoint("TOPLEFT")
                trigger:SetScript("OnClick", function(_, _, down) if not down then action() end end)
                trigger:Show()
                SetOverrideBindingClick(frame, true, key, name)
            end
            -- Wheel rings, and the menu's wheel switch: Ctrl-F11 shows it, Ctrl-F12 returns the stock grid.
            -- Next action page turns like the right chevron, through all six pages.
            SetOverrideBindingClick(frame, true, "N", "WeHavePhonesTouchPage2")
            SetOverrideBindingClick(frame, true, "SHIFT-F10", "WeHavePhonesTouchWheelNext")
            SetOverrideBindingClick(frame, true, "SHIFT-F11", "WeHavePhonesTouchWheelPrevious")
            for key, on in pairs({["CTRL-F11"] = true, ["CTRL-F12"] = false}) do
                local name = "WeHavePhonesTouchWheel" .. (on and "On" or "Off")
                local trigger = _G[name] or CreateFrame("Button", name, UIParent)
                trigger:RegisterForClicks("AnyUp", "AnyDown")
                trigger:SetSize(1, 1)
                trigger:SetPoint("TOPLEFT")
                trigger:SetScript("OnClick", function(_, _, down) if not down then SetWheel(on) end end)
                trigger:Show()
                SetOverrideBindingClick(frame, true, key, name)
            end
            -- A camera drag holds F12. WoW's mouselook turns the camera and the character like a
            -- held right button, but its release never right-clicks the NPC in the middle of the screen.
            local look = _G.WeHavePhonesTouchMouselook or CreateFrame("Button", "WeHavePhonesTouchMouselook", UIParent)
            look:RegisterForClicks("AnyUp", "AnyDown")
            look:SetSize(1, 1)
            look:SetPoint("TOPLEFT")
            look:SetScript("OnClick", function(_, _, down)
                if down then MouselookStart() elseif IsMouselooking() then MouselookStop() end
            end)
            look:Show()
            SetOverrideBindingClick(frame, true, "F12", "WeHavePhonesTouchMouselook")
            local corpse = CreateFrame("Button", "WeHavePhonesTouchCorpseTrigger", UIParent, "SecureActionButtonTemplate")
            corpse:RegisterForClicks("AnyUp", "AnyDown")
            corpse:SetSize(1, 1)
            corpse:SetPoint("TOPLEFT")
            corpse:SetAttribute("type", "macro")
            corpse:SetAttribute("macrotext", "/target [@softinteract,exists,dead]")
            corpse:SetScript("PostClick", function(_, _, down)
                if down then return end
                if not UnitExists("target") or not UnitIsDead("target") then
                    Notice("Face a nearby lootable corpse, then hold Target again.")
                end
            end)
            corpse:Show()
            SetOverrideBindingClick(frame, true, "F10", "WeHavePhonesTouchCorpseTrigger")
            print("WeHavePhones touch: tap Controls to play. Menu has every window and the touch guide. Hold a hotbar slot to change it.")
        end
        UniformScale()
        Layout()
        ShowPointerRest(true)
    else
        CVars.Restore(account)
        ShowPointerRest(false)
        if db.actionBars and SetActionBarToggles then
            SetActionBarToggles(unpack(db.actionBars))
            db.actionBars = nil
        end
        if db.chat and ChatFrame1 then
            -- Chat placed in Edit Mode returns there, other chat to where it was before touch.
            local place = db.chat.edit or db.chat
            Unanchor(ChatFrame1)
            Anchor(ChatFrame1, place.point, (place.relative and _G[place.relative]) or UIParent, place.relativePoint, place.x, place.y)
            ChatFrame1:SetSize(place.width, place.height)
            db.chat = nil
        end
        for _, name in ipairs({"ObjectiveTrackerFrame", "PlayerCastingBarFrame", "CastingBarFrame"}) do
            local state, object = db.hud and db.hud[name], _G[name]
            if state and state.detached and object and object.ApplySystemAnchor then
                -- Let Edit Mode return the frame to its configured anchor or managed container.
                if state.scale then Rescale(object, state.scale) end
                db.hud[name] = nil
                -- At login Edit Mode has not read its layout yet and anchors the frame itself later.
                if not object.IsInitialized or object:IsInitialized() then object:ApplySystemAnchor() end
            end
        end
        RestoreHud()
        RestoreStanceGrid()
        for editBox in pairs(editBoxes) do LowerEditBox(editBox) end
        for object, state in pairs(workspaceOriginal) do RestoreGeometry(object, state) end
        workspaceOriginal = {}
        ClearOverrideBindings(frame)
    end
end

frame:RegisterEvent("PLAYER_LOGIN")
frame:RegisterEvent("PLAYER_ENTERING_WORLD")
frame:RegisterEvent("PLAYER_REGEN_ENABLED")
frame:RegisterEvent("PLAYER_REGEN_DISABLED")
frame:RegisterEvent("UI_SCALE_CHANGED")
frame:RegisterEvent("DISPLAY_SIZE_CHANGED")
frame:RegisterEvent("ACTIONBAR_PAGE_CHANGED")
frame:RegisterEvent("QUEST_LOG_UPDATE")
frame:RegisterEvent("QUEST_WATCH_UPDATE")
frame:RegisterEvent("UPDATE_SHAPESHIFT_FORMS")
frame:RegisterEvent("UNIT_PET")
frame:RegisterEvent("GROUP_ROSTER_UPDATE")
if frame.RegisterUnitEvent then frame:RegisterUnitEvent("UNIT_AURA", "player") end
pcall(frame.RegisterEvent, frame, "GLOBAL_MOUSE_UP")
local buffRows
frame:SetScript("OnEvent", function(_, event)
    if event == "PLAYER_ENTERING_WORLD" then loadedAt = GetTime() end
    if event == "ACTIONBAR_PAGE_CHANGED" then
        UpdatePager()
    elseif event == "GLOBAL_MOUSE_UP" then
        -- Remember where a tap touched the world. Over the world WoW reports no frame under
        -- the pointer, or WorldFrame.
        local focus = GetMouseFoci and GetMouseFoci()[1] or GetMouseFocus and GetMouseFocus()
        frame.tapX = nil
        if enabled and (not focus or focus == WorldFrame) then
            frame.tapX, frame.tapY = GetCursorPosition()
            frame.tapAt, frame.tapUnit = GetTime(), nil
        end
    elseif event == "UNIT_AURA" then
        -- A new row of buffs moves the debuffs down, in combat as well. The tracker follows after combat.
        if retail then
            QueueAuras()
        else
            local rows = BuffRows()
            if enabled and applied and rows ~= buffRows then buffRows = rows PositionAuras() end
        end
    elseif event == "PLAYER_REGEN_DISABLED" then
        if editor then editor:Hide() end
        -- Combat returns chat to its few rows, out of the way of the fight. A message being
        -- typed stays open with its text, and chat returns to its few rows once it is sent.
        if activeChatEdit then collapseAfterTyping = true
        elseif chatLarge then SetChatLarge(false) end
        if inventoryStrip then inventoryStrip:Hide() end
    elseif event == "UI_SCALE_CHANGED" or event == "DISPLAY_SIZE_CHANGED" then
        C_Timer.After(0, function() if enabled and applied then UniformScale() Layout() ShowPointerRest(true) end end)
    elseif event == "QUEST_LOG_UPDATE" or event == "QUEST_WATCH_UPDATE" or event == "UPDATE_SHAPESHIFT_FORMS" or event == "UNIT_PET" or event == "GROUP_ROSTER_UPDATE" then
        if enabled and applied then QueueHud() end
    else Apply() end
end)
