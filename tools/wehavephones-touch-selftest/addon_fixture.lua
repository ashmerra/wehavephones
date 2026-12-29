local original = {GamePadEnable="1", InputDeviceInterfaceStyle="1", useUiScale="0", uiScale="0.64", lootUnderMouse="1", alwaysCompareItems="0",
    SoftTargetInteract="1", SoftTargetInteractArc="0", SoftTargetIconInteract="0", nameplateShowEnemies="0"}
local values, held, objects, all = {}, {}, {}, {}
-- The interface sizes the touch menu offers, matching MobileTouchSetup.SCALES.
local TOUCH_SCALES = {.75,.9,1.1,1.25,1.5,1.75}
-- The native control size for the current interface size, as in MobileTouchLayout.controlScale.
local function controls() return .5+(WeHavePhonesTouchDB.touchScale or 1.5)/3 end
for k,v in pairs(original) do values[k]=v end
local combat, cursor, layout, notices, actionPage = false, nil, 0, 0, 1
local extraBars = {false,false,true,false,false,false,false}
local actions = {[1]={"spell",101}, [61]={"item",500}}
local targetExists, targetDead = false, false
local buffs = 0
local clock = 0
function GetTime() return clock end
WOW_PROJECT_MAINLINE, WOW_PROJECT_CLASSIC, WOW_PROJECT_ID, BOOKTYPE_SPELL = 1, 2, FIXTURE_PROJECT or 2, "spell"
WOW_PROJECT_BURNING_CRUSADE_CLASSIC, WOW_PROJECT_MISTS_CLASSIC = 5, 19
tinsert, UISpecialFrames, unpack = table.insert, {}, table.unpack or unpack
-- Blizzard's paging skips pages that enabled stock bars show. Writing this table taints the Spellbook.
VIEWABLE_ACTION_BAR_PAGES = setmetatable({}, {__index={1,1,1,1}, __newindex=function() error("VIEWABLE_ACTION_BAR_PAGES is Blizzard's") end})
local methods = {}
local secureHooks = {}
function methods:SetScale(value)
    assert(not combat or (self==ObjectiveTrackerFrame or self==ChatFrame1ButtonFrame) and not self:IsProtected())
    self.scale=value
end
function methods:GetScale() return self.scale or 1 end
function methods:GetAlpha() return self.alpha or 1 end
function methods:SetAlpha(value) self.alpha=value end
function methods:GetWidth() return self.width or 1600 end
function methods:GetHeight() return self.height or 900 end
function methods:SetSize(w,h) self.width,self.height=w,h end
function methods:SetWidth(w) self.width=w end
function methods:SetHeight(h) self.height=h end
local function topRect(object)
    -- Left, bottom, width and height in UIParent units, from the object's single anchor.
    local s=object:GetEffectiveScale()/UIParent:GetEffectiveScale()
    local point,_,relativePoint,x,y=unpack(object.point)
    local W,H=UIParent:GetWidth(),UIParent:GetHeight()
    local ax=relativePoint:find("LEFT") and 0 or relativePoint:find("RIGHT") and W or W/2
    local ay=relativePoint:find("TOP") and H or relativePoint:find("BOTTOM") and 0 or H/2
    ax,ay=ax+x*s,ay+y*s
    local w,h=object:GetWidth()*s,object:GetHeight()*s
    local left=point:find("LEFT") and ax or point:find("RIGHT") and ax-w or ax-w/2
    local bottom=point:find("TOP") and ay-h or point:find("BOTTOM") and ay or ay-h/2
    return left,bottom,w,h
end
-- Like WoW, edges are in the object's own scaled coordinates.
function methods:GetBottom()
    if not self.point or self.point[2]~=UIParent then return nil end
    local _,bottom=topRect(self)
    return bottom*UIParent:GetEffectiveScale()/self:GetEffectiveScale()
end
function methods:GetLeft()
    if not self.point or self.point[2]~=UIParent then return nil end
    return topRect(self)*UIParent:GetEffectiveScale()/self:GetEffectiveScale()
end
function methods:GetRight()
    if not self.point or self.point[2]~=UIParent then return nil end
    local left,_,w=topRect(self)
    return (left+w)*UIParent:GetEffectiveScale()/self:GetEffectiveScale()
end
function methods:SetPoint(...) self.point={...} if self.action then layout=layout+1 end end
function methods:GetPoint() return unpack(self.point or {"BOTTOMLEFT",UIParent,"BOTTOMLEFT",2,3}) end
function methods:GetName() return self.name end
function methods:GetNumPoints() return self.point and 1 or 0 end
function methods:GetParent() return self.parent end
function methods:SetParent(parent) assert(not combat) self.parent=parent end
function methods:IsProtected() return self.protected or false end
function methods:GetEffectiveScale()
    return self:GetScale()*((not self.ignoreParentScale and self.parent) and self.parent:GetEffectiveScale() or 1)
end
function methods:IsShown() return self.visible==true end
-- Restricted snippets may change attributes in combat. Everything else may not.
local secure=false
local function runSnippet(code, header, ...)
    local was=secure
    secure=true
    assert(load(header..code,"snippet","t",_ENV))(...)
    secure=was
end
function methods:SetAttribute(key,value)
    assert(not combat or secure)
    self[key]=value
    if key:sub(1,1)=="_" then return end
    if self._onattributechanged then runSnippet(self._onattributechanged,"local self,name,value=...\n",self,key,value) end
    if self.scripts.OnAttributeChanged then self.scripts.OnAttributeChanged(self,key,value) end
end
function methods:GetAttribute(key) return self[key] end
function SecureHandlerSetFrameRef(frame,label,object) frame.refs=frame.refs or {} frame.refs[label]=object end
function methods:GetFrameRef(label) return self.refs[label] end
-- A wrapped script runs its header's restricted snippet before the frame's own handler.
function SecureHandlerWrapScript(object,script,header,preBody)
    assert(header.template and header.template:find("SecureHandlerBaseTemplate"))
    object.wrapped=object.wrapped or {}
    object.wrapped[script]=preBody
end
-- A secure click: the handler's own snippet, as WoW runs it from a binding or a tap.
function secureClick(object,button,down)
    runSnippet(object._onclick,"local self,button,down=...\n",object,button,down)
end
-- State drivers for the special bars: "[conditions] show; hide" or the reverse.
local drivers, special = {}, false
local function drive(object)
    local condition=drivers[object]
    object.visible=(condition:find("show; hide$")~=nil)==special
end
-- Other state drivers, such as the wheel's stance pages: "[bonusbar:1] 1; ...; 0".
-- WoW sets the state attribute securely, in combat as well, and only when the value changes.
local stateDrivers, bonusBar = {}, 0
function SecureCmdOptionParse(condition)
    for clause in (condition..";"):gmatch("%s*(.-);") do
        local test,value=clause:match("^%[(.-)%]%s*(.*)$")
        if not test then return clause end
        local page=test:match("^bonusbar:(%d+)$")
        assert(page,"Unknown macro condition "..test)
        if bonusBar==tonumber(page) then return value end
    end
end
local function driveState(object,state)
    local value=SecureCmdOptionParse(stateDrivers[object][state])
    if object["state-"..state]~=value then
        local was=secure
        secure=true
        object:SetAttribute("state-"..state,value)
        secure=was
    end
end
function RegisterStateDriver(object,state,condition)
    assert(not combat)
    if state=="visibility" then
        drivers[object]=condition
        drive(object)
        return
    end
    stateDrivers[object]=stateDrivers[object] or {}
    stateDrivers[object][state]=condition
    driveState(object,state)
end
function UnregisterStateDriver(object,state)
    assert(not combat)
    if state=="visibility" then drivers[object]=nil
    elseif stateDrivers[object] then stateDrivers[object][state]=nil end
end
function setSpecialBar(value)
    special=value
    for object in pairs(drivers) do drive(object) end
end
-- Change stance or form: Blizzard's bonus bar offset, and let every state driver follow.
function setBonusBar(value)
    bonusBar=value
    for object,states in pairs(stateDrivers) do
        for state in pairs(states) do driveState(object,state) end
    end
end
function methods:RegisterForClicks(...) self.clicks={...} end
function methods:SetScript(name,fn) self.scripts[name]=fn end
function methods:HookScript(name,fn) self.scripts[name]=fn end
function methods:Show() self.visible=true end
function methods:Hide() self.visible=false end
function methods:SetShown(v) self.visible=v end
function methods:SetEnabled(v) self.enabled=v end
function methods:SetText(v) self.text=v end
function methods:SetFontString(label) self.font=label end
function methods:SetTexCoord(...) self.texCoord={...} end
function methods:SetFont(...) self.fontFile={...} end
function methods:GetFontString() return self.font end
function methods:GetID() return self.id end
function methods:SetVertexColor(...) self.color={...} end
function methods:SetTextColor(...) self.textColor={...} end
function methods:CreateLine() return CreateFrame("Line") end
function methods:GetHighlightTexture() return self.highlight end
function methods:SetHighlightTexture() self.highlight=CreateFrame("Texture") end
function methods:IsOwned(owner) return self.owner==owner end
function methods:GetOwner() return self.owner end
function methods:SetAnchorType(anchor) self.anchor=anchor end
for _,name in ipairs({"RegisterEvent","RegisterUnitEvent","ClearAllPoints","SetFrameStrata","EnableMouse","SetClampedToScreen","SetBackdrop",
    "SetTexture","SetJustifyH","SetBackdropColor","SetBackdropBorderColor","SetGradient","SetThickness",
    "SetColorTexture","SetAllPoints","SetHitRectInsets"}) do methods[name]=function() end end
function methods:EnableMouse(enabled) self.mouse=enabled end
function methods:GetFrameLevel() return self.level or 1 end
function methods:SetFrameLevel(level) self.level=level end
function methods:SetStartPoint(...) self.start={...} end
function methods:SetEndPoint(...) self.finish={...} end
function CreateColor(r,g,b,a) return {r=r,g=g,b=b,a=a} end
function UnitBuff(_,i) if i<=buffs then return "Buff "..i end end
function CreateFrame(_,name,parent,template)
    local object=setmetatable({name=name, scripts={}, parent=parent, template=template}, {__index=methods})
    -- Blizzard's action buttons are 45 units on Retail and 36 on Classic.
    if template and template:find("ActionBarButtonTemplate") then object.width,object.height=45,45 end
    if name then objects[name]=object _G[name]=object end
    table.insert(all,object)
    return object
end
function methods:CreateFontString() return CreateFrame("FontString") end
function methods:CreateTexture() return CreateFrame("Texture") end
UIParent=CreateFrame("Frame","UIParent")
ChatFrame1=CreateFrame("Frame","ChatFrame1",UIParent)
ChatFrame1:SetSize(300,150)
ChatFrame1Tab=CreateFrame("Button","ChatFrame1Tab",UIParent)
ChatFrame2Tab=CreateFrame("Button","ChatFrame2Tab",UIParent)
CHAT_FRAMES={"ChatFrame1","ChatFrame2"}
function ChatFrame1:GetFont() return "Fonts\\ARIALN.TTF",14 end
ChatFrame1ButtonFrame=CreateFrame("Frame","ChatFrame1ButtonFrame",ChatFrame1)
ChatFrame1ButtonFrame:SetSize(29,184)
function ChatFrame1ButtonFrame:Layout() end
GameTooltip=CreateFrame("GameTooltip","GameTooltip")
function GameTooltip_SetDefaultAnchor(tooltip)
    tooltip:SetPoint("BOTTOMRIGHT",UIParent,"BOTTOMRIGHT",0,0)
end
function SetItemRef() end
-- Retail runs these after WoW fills a unit tooltip, including the world's mouseover tooltip.
local unitPostCalls={}
Enum={TooltipDataType={Unit=2}}
TooltipDataProcessor={AddTooltipPostCall=function(kind,callback)
    if kind==Enum.TooltipDataType.Unit then unitPostCalls[#unitPostCalls+1]=callback end
end}
local function showUnitTooltip()
    GameTooltip:Show()
    for _,callback in ipairs(unitPostCalls) do callback(GameTooltip) end
end
WorldFrame=CreateFrame("Frame","WorldFrame")
local mouseFocus, mouseover = WorldFrame, nil
function GetMouseFoci() return {mouseFocus} end
function UnitGUID(unit) if unit=="mouseover" then return mouseover end end
ChatFrame1EditBox=CreateFrame("EditBox","ChatFrame1EditBox",UIParent)
ChatFrame1EditBox:SetSize(300,32)
ChatFrame1EditBox:SetPoint("TOPLEFT",ChatFrame1,"BOTTOMLEFT",-5,-2)
-- Classic Era 1.15 activates chat through ChatFrameUtil. The old globals are aliases.
ChatFrameUtil={ActivateChat=function(editBox) editBox:Show() end, DeactivateChat=function(editBox) editBox:Hide() end}
ChatEdit_ActivateChat, ChatEdit_DeactivateChat = ChatFrameUtil.ActivateChat, ChatFrameUtil.DeactivateChat
local macroFrames, helpFrames = 0, 0
function ShowMacroFrame() macroFrames=macroFrames+1 end
function ToggleHelpFrame() helpFrames=helpFrames+1 end
-- Classic Era's Edit Mode preset positions at the top of the screen.
for _, top in ipairs({{"MinimapCluster",192,192,"TOPRIGHT",0,0},{"PlayerFrame",232,100,"TOPLEFT",-1,0},
    {"TargetFrame",232,100,"TOPLEFT",232,-4},{"BuffFrame",385,45,"TOPRIGHT",-187,-13},{"DebuffFrame",280,45,"TOPRIGHT",-202,-152},
    {"UIWidgetTopCenterContainerFrame",300,40,"TOP",0,-15}}) do
    local object=CreateFrame("Frame",top[1],UIParent)
    object:SetSize(top[2],top[3])
    object:SetPoint(top[4],UIParent,top[4],top[5],top[6])
    object:Show()
end
MultiBarBottomLeft=CreateFrame("Frame","MultiBarBottomLeft")
MultiBarBottomRight=CreateFrame("Frame","MultiBarBottomRight")
CastingBarFrame=CreateFrame("StatusBar","CastingBarFrame",UIParent)
CastingBarFrame:SetSize(200,20)
CastingBarFrame:SetPoint("BOTTOM",UIParent,"BOTTOM",0,60)
function ChatFrame1:ApplySystemAnchor() self:SetPoint("BOTTOMLEFT", UIParent, "BOTTOMLEFT", 0, 0) end
function hooksecurefunc(object,name,callback)
    if type(object)=="string" then callback,name,object=name,object,_G end
    local original=object[name]
    secureHooks[#secureHooks+1]={object,name,original}
    object[name]=function(...) original(...) callback(...) end
end
UIErrorsFrame={AddMessage=function() notices=notices+1 end}
function geterrorhandler() return error end
Settings={
    GetValue=function() return nil end,
    SetValue=function() error("Settings proxies are unavailable before their definitions load") end,
}
function GetActionBarToggles() return unpack(extraBars) end
function SetActionBarToggles(...) extraBars={...} end
function ChatFrame1:BreakFromFrameManager() self.detached=true end
C_Timer={After=function(_,fn) fn() end}
function GetCVar(k) return values[k] end
function SetCVar(k,v) values[k]=v end
function SetOverrideBinding(_,_,key,action) held[key]=action end
function SetOverrideBindingClick(_,_,key,name) held[key]=name end
function ClearOverrideBindings() held={} end
function InCombatLockdown() return combat end
function MouselookStart() mouselook=true end
function MouselookStop() mouselook=false end
function IsMouselooking() return mouselook==true end
function IsModifierKeyDown() return false end
function UnitExists() return targetExists end
function UnitIsDead() return targetDead end
function GetCursorInfo() if cursor then return cursor[1],cursor[2] end end
function ClearCursor() cursor=nil end
function GetActionInfo(slot) if actions[slot] then return unpack(actions[slot]) end end
C_ActionBar={
    GetActionBarPage=function() return actionPage end,
    SetActionBarPage=function(value)
        actionPage=value
        for i=1,12 do _G["ActionButton"..i].action=(value-1)*12+i end
    end,
}
-- WoW's restricted snippets see C_ActionBar.GetActionBarPage under this name.
function GetActionBarPage() return C_ActionBar.GetActionBarPage() end
function PickupAction(slot) assert(not combat) cursor=actions[slot] actions[slot]=nil end
function PickupSpell(id) cursor={"spell",id} end
function PickupItem(id) cursor={"item",id} end
function PickupMacro(id) cursor={"macro",id} end
function PickupSpellBookItem(slot) cursor={"spell",100+slot} end
function PlaceAction(slot) assert(not combat) actions[slot],cursor=cursor,actions[slot] end
function GetNumSpellTabs() return WOW_PROJECT_ID==19 and 3 or 1 end
function GetSpellTabInfo(tab)
    if WOW_PROJECT_ID==19 then
        return "Test",nil,(tab-1)*4,4,nil,tab==2 and 253 or 0,tab==3
    end
    return "Test",nil,0,3
end
function GetSpellBookItemInfo(slot) return slot==4 and "FUTURESPELL" or "SPELL",100+slot end
function IsPassiveSpell(slot) return slot==2 end
function GetSpellBookItemName(slot) return "Spell "..slot,"Rank 1" end
function GetSpellBookItemTexture(slot) return slot end
C_Container={
    GetContainerNumSlots=function(bag) return bag==0 and 1 or 0 end,
    GetContainerItemInfo=function() return {itemID=500,iconFileID=55} end,
    PickupContainerItem=function() cursor={"item",500} end,
}
function GetItemInfo() return "Test item" end
equipped={}
function GetInventoryItemID(_,slot) return equipped[slot] end
function GetInventoryItemLink() return nil end
function GetInventoryItemTexture(_,slot) return equipped[slot] and 60+slot end
function IsInventoryItemLocked() return false end
function GetItemSpell(id) if id==700 then return "Use trinket",7000 end end
function PickupInventoryItem(slot) cursor={"item",equipped[slot]} end
function GetNumMacros() return 1,1 end
function GetMacroInfo(i) return "Macro "..i,i end

for i=1,12 do
    local main=CreateFrame("Button","ActionButton"..i,UIParent)
    main:SetSize(36,36)
    main.action=i
    function main:SetTooltip()
        GameTooltip.owner=self
        GameTooltip.contents="Action "..self.action
        GameTooltip.anchor="ANCHOR_RIGHT"
        GameTooltip:SetPoint("BOTTOMRIGHT",UIParent,"BOTTOMRIGHT",0,0)
        GameTooltip:Show()
    end
    local extra=CreateFrame("Button","MultiBarBottomLeftButton"..i)
    extra.action=60+i
    local middle=CreateFrame("Button","MultiBarBottomRightButton"..i)
    middle.action=48+i
end
for _, name in ipairs({"StanceBar","PetActionBar","PossessActionBar","MicroMenuContainer","BagsBar","MicroButtonAndBagsBar","StatusTrackingBarManager"}) do
    local object=CreateFrame("Frame",name,UIParent)
    object:SetSize(name=="StatusTrackingBarManager" and 1024 or 360,30)
    object:SetPoint("BOTTOMLEFT",UIParent,"BOTTOMLEFT",2,3)
    object:Show()
end
-- Blizzard's stance bar lays out a container per form. A druid can have six.
local stanceContainers={}
for i=1,6 do
    local container=CreateFrame("Frame","StanceButtonContainer"..i,StanceBar)
    container:SetSize(30,30)
    container:SetPoint("TOPLEFT",StanceBar,"TOPLEFT",(i-1)*33,0)
    stanceContainers[i]=container
end
local function setForms(count)
    StanceBar.shownButtonContainers={}
    for i=1,count do StanceBar.shownButtonContainers[i]=stanceContainers[i] end
end
setForms(2)
-- Forever's swing timers, which Blizzard stacks above the action bar.
SwingTimerMainHandFrame=CreateFrame("Frame","SwingTimerMainHandFrame",UIParent)
SwingTimerMainHandFrame:SetSize(426,30)
SwingTimerMainHandFrame:SetPoint("BOTTOM",UIParent,"BOTTOM",0,120)
QuestWatchFrame=CreateFrame("Frame",FIXTURE_PROJECT==19 and "WatchFrame" or "QuestWatchFrame",UIParent)
QuestWatchFrame:SetSize(280,160)
QuestWatchFrame:SetPoint("TOPRIGHT",UIParent,"TOPRIGHT",-10,-200)
QuestWatchFrame:Show()
PartyFrame=CreateFrame("Frame","PartyFrame",UIParent)
PartyFrame:SetSize(144,320)
PartyFrame.Background=CreateFrame("Frame",nil,PartyFrame)
PartyFrame.Background:SetAlpha(.6)
for i=1,4 do
    local member=CreateFrame("Button",nil,PartyFrame)
    PartyFrame["MemberFrame"..i]=member
    member:SetSize(128,53)
    member:SetPoint("TOPLEFT",PartyFrame,"TOPLEFT",0,-(i-1)*80)
    member:Hide()
end
function PartyFrame:Layout()
    for i=1,4 do self["MemberFrame"..i]:SetPoint("TOPLEFT",self,"TOPLEFT",0,-(i-1)*80) end
end
ContainerFrame1=CreateFrame("Frame","ContainerFrame1",UIParent)
ContainerFrame1.bags={}
function ShowUIPanel(object) object:Show() end
function HideUIPanel(object) object:Hide() end
function UpdateUIPanelPositions() end
function UpdateContainerFrameAnchors() end
function CloseAllBags()
    for i=1,12 do if _G["ContainerFrame"..i] then _G["ContainerFrame"..i]:Hide() end end
    ContainerFrame1.bags={}
    UpdateContainerFrameAnchors()
end
function OpenBag(id)
    local object=_G["ContainerFrame"..(id+1)]
    object:Show()
    local found=false
    for _,name in ipairs(ContainerFrame1.bags) do if name==object:GetName() then found=true end end
    if not found then ContainerFrame1.bags[#ContainerFrame1.bags+1]=object:GetName() end
    UpdateContainerFrameAnchors()
end
function OpenAllBags()
    for _,name in ipairs(ContainerFrame1.bags) do if _G[name]:IsShown() then return end end
    for id=0,4 do if C_Container.GetContainerNumSlots(id)>0 then OpenBag(id) end end
end
function UIParent_ManageFramePositions()
    StanceBar:SetPoint("BOTTOMLEFT",UIParent,"BOTTOMLEFT",0,0)
    PetActionBar:SetPoint("BOTTOMLEFT",UIParent,"BOTTOMLEFT",0,0)
end
local active
-- The chat size icon: arrows pointing out to the corners, or in toward the center.
local function chatIcon()
    local line=objects.WeHavePhonesTouchChatSize.lines[1]
    return line.finish[3]>line.start[3] and "out" or "in"
end
local function boot(enabled, scale, wheel, launch, wheelX, wheelY, density, fullControlScale, extraBar)
    -- Reloading WoW discards the previous Lua runtime and its secure hooks.
    -- Keep the DB and frame geometry here, but never run old enabled callbacks
    -- while exercising a new disabled addon instance.
    for i=#secureHooks,1,-1 do
        local hook=secureHooks[i]
        hook[1][hook[2]]=hook[3]
    end
    secureHooks={}
    unitPostCalls={}
    local chunk=assert(load(ADDON,"Touch.lua"))
    local before=#all
    chunk("WeHavePhonesTouch",{enabled=enabled,scale=scale,wheel=wheel,wheelLaunch=launch,wheelX=wheelX,wheelY=wheelY,density=density,fullControlScale=fullControlScale,extraBar=extraBar,toolbarBottom=TOOLBAR_BOTTOM})
    active=all[before+1]
    active.scripts.OnEvent(active,"PLAYER_LOGIN")
end
local function clickText(text)
    for i=#all,1,-1 do
        local button=all[i]
        if (button.text==text or (button.font and button.font.text==text)) and button.scripts.OnClick then button.scripts.OnClick(button) return end
    end
    error("Missing button "..text)
end
local function pageClick(name)
    -- Emulate Blizzard's secure actionbar action from the configured attributes.
    -- This path must not depend on an insecure OnClick callback or Layout in combat.
    local button=objects[name]
    assert(button.type=="actionbar" and button.scripts.OnClick==nil)
    runSnippet(button.wrapped.OnClick,"local self,button,down=...\n",button,"LeftButton",false)
    -- Blizzard's actionbar action turns to a numeric page directly, without VIEWABLE_ACTION_BAR_PAGES.
    C_ActionBar.SetActionBarPage(assert(tonumber(button.action)))
    active.scripts.OnEvent(active,"ACTIONBAR_PAGE_CHANGED")
end
local function edit(button)
    button.scripts.OnMouseUp(button,"RightButton")
end
boot(false)
assert(next(held)==nil and UIParent:GetScale()==1)
boot(true)
assert(values.useUiScale=="1" and values.GamePadEnable=="1" and values.InputDeviceInterfaceStyle=="1" and not extraBars[1] and not extraBars[2] and extraBars[3])
assert(UIParent:GetScale()==1.5 and layout==12)
assert(held.N=="WeHavePhonesTouchPage2","Next action page turns like the right chevron, through all six pages")
assert(not MultiBarBottomLeft.visible and not MultiBarBottomRight.visible,"extra grids do not take camera space")
assert(objects.WeHavePhonesTouchPark and not objects.WeHavePhonesTouchPark.visible
    and MultiBarBottomLeft:GetParent()==objects.WeHavePhonesTouchPark and MultiBarBottomRight:GetParent()==objects.WeHavePhonesTouchPark,
    "a hidden parent keeps the extra grids out of sight when a stance change shows them")
assert(held.W=="MOVEFORWARD" and held.F9==nil,"the old in-game touch panel is gone")
assert(held["CTRL-SHIFT-F1"]=="TOGGLECHARACTER0" and held["CTRL-SHIFT-F4"]=="TOGGLEQUESTLOG" and held["CTRL-SHIFT-F10"]=="TOGGLEGAMEMENU"
    and held["CTRL-SHIFT-F11"]=="FOLLOWTARGET" and held["CTRL-SHIFT-F12"]=="REPLY" and held["SHIFT-F7"]=="NAMEPLATES" and held["CTRL-ALT-F7"]==nil,
    "the touch menu opens windows and helpers through stock bindings")
local function menuChord(key)
    local trigger=objects[held[key]]
    assert(trigger and trigger.clicks[1]=="AnyUp" and trigger.clicks[2]=="AnyDown","menu triggers accept either click phase")
    trigger.scripts.OnClick(trigger,"LeftButton",true)
    trigger.scripts.OnClick(trigger,"LeftButton",false)
end
local look=objects[held.F12]
assert(look and look.clicks[1]=="AnyUp" and look.clicks[2]=="AnyDown","the camera key reaches the mouselook trigger on both phases")
combat=true
look.scripts.OnClick(look,"LeftButton",true)
assert(IsMouselooking(),"holding the camera key starts mouselook, also in combat")
look.scripts.OnClick(look,"LeftButton",false)
assert(not IsMouselooking(),"releasing the camera key stops mouselook without a right click")
combat=false
menuChord("SHIFT-F1")
menuChord("SHIFT-F2")
assert(macroFrames==1 and helpFrames==1,"Macros and Help open once per chord, not on both click phases")
assert(values.nameplateShowEnemies=="1","enemy nameplates give steadier tap targets")
assert(held.F1=="TARGETSELF" and held.F2=="TARGETPARTYMEMBER1" and held.F5=="TARGETPARTYMEMBER4"
    and held.F6=="TARGETNEARESTFRIEND" and held.G=="ASSISTTARGET", "friendly targets use standard secure bindings")
assert(held.F7=="TOGGLERUN" and held.F11=="SITORSTAND", "walking and held descent use Classic's actual binding names")
assert(values.lootUnderMouse=="0", "loot opens in a fitted panel rather than under a thumb")
assert(values.alwaysCompareItems=="1","Inspect can show equipment comparisons without a held modifier")
assert(not MicroMenuContainer.visible and not BagsBar.visible and not MicroButtonAndBagsBar.visible,
    "menu and bag shortcuts no longer overlap the class controls")
if FIXTURE_PROJECT==19 then
    local space=objects.WeHavePhonesTouchTrackerSpace
    assert(WatchFrame:GetParent()==space and WatchFrame:GetScale()==1,
        "MoP tracker and its bounded parent use the same coordinate scale")
    local height,scale=space:GetHeight(),space:GetScale()
    for i=1,50 do
        WatchFrame:SetHeight(900)
        UIParent_ManageFramePositions()
    end
    assert(space:GetHeight()==height and space:GetScale()==scale and WatchFrame:GetHeight()==height,
        "stock tracker updates cannot feed a changing height back into its scale")
else
    assert(QuestWatchFrame.point[3]=="CENTER","the stock tracker keeps its center-relative touch anchor")
end
assert(PossessActionBar.point[4]==PetActionBar.point[4] and PossessActionBar.point[5]==PetActionBar.point[5],
    "possession retains its secure commands in the pet footer")
Questie_BaseFrame=CreateFrame("Frame","Questie_BaseFrame",UIParent)
Questie_BaseFrame:SetSize(300,180)
Questie_BaseFrame:SetScale(.85)
Questie_BaseFrame:SetPoint("TOPRIGHT",UIParent,"TOPRIGHT",-2,-200)
Questie_BaseFrame:Show()
active.scripts.OnUpdate(active,.3)
Questie_BaseFrame:SetPoint("TOPLEFT",UIParent,"TOPLEFT",120,-240)
Questie_BaseFrame:SetSize(320,200)
active.scripts.OnEvent(active,"QUEST_LOG_UPDATE")
assert(Questie_BaseFrame.point[3]=="TOPLEFT" and Questie_BaseFrame.point[4]==120
    and Questie_BaseFrame.point[5]==-240 and Questie_BaseFrame:GetScale()==.85
    and Questie_BaseFrame:GetWidth()==320 and Questie_BaseFrame:GetHeight()==200,
    "addon tracker movement and size remain under the player's control")
assert(QuestWatchFrame.visible and not WeHavePhonesTouchDB.hud.Questie_BaseFrame,
    "addon trackers never hide the stock tracker or enter the touch layout's saved state")
for _,hook in ipairs(secureHooks) do
    assert(hook[1]~=Questie_BaseFrame,"addon trackers have no touch layout hooks")
end
local getRight=TargetFrame.GetRight
TargetFrame.GetRight=function() error("fixture layout failure") end
assert(not pcall(active.scripts.OnEvent,active,"GROUP_ROSTER_UPDATE"),"layout errors are still reported")
TargetFrame.GetRight=getRight
active.scripts.OnEvent(active,"GROUP_ROSTER_UPDATE")
assert(QuestWatchFrame.point[3]==(FIXTURE_PROJECT==19 and "TOPLEFT" or "CENTER"),
    "one failed layout never blocks the next stock tracker layout")
assert(values.SoftTargetInteract=="3" and values.SoftTargetInteractArc=="1" and values.SoftTargetIconInteract=="1",
    "mouse-based touch enables nearby interaction with a visible front-cone target")
local corpse=objects.WeHavePhonesTouchCorpseTrigger
assert(held.F10==corpse.name and corpse.type=="macro" and corpse.macrotext=="/target [@softinteract,exists,dead]",
    "corpse selection uses a dead-only secure macro with no living-target fallback")
assert(corpse.scripts.OnClick==nil,"corpse targeting never runs from an insecure click callback")
local beforeCorpseNotice=notices
corpse.scripts.PostClick(corpse,"LeftButton",true)
assert(notices==beforeCorpseNotice,"press phase does not duplicate failure notices")
corpse.scripts.PostClick(corpse,"LeftButton",false)
assert(notices==beforeCorpseNotice+1,"missing corpse gives a useful range and facing hint")
targetExists,targetDead=true,true
corpse.scripts.PostClick(corpse,"LeftButton",false)
assert(notices==beforeCorpseNotice+1,"selected corpses need no extra status text")
for i=1,12 do
    assert(math.abs(_G["ActionButton"..i].scale-1.35)<.001,"35 percent larger default actions")
    assert(_G["ActionButton"..i].type2=="" and _G["ActionButton"..i].clicks[1]=="LeftButtonUp")
end
assert(ActionButton1.point[3]=="CENTER", "main grid uses the screen center")
assert(ActionButton8.point[3]=="CENTER" and ActionButton9.point[3]=="CENTER", "both action groups use the same anchor")
assert(ActionButton9.point[5]==ActionButton12.point[5],"middle group is only one row")
assert(math.abs(ActionButton1.point[5]*1.35+UIParent:GetHeight()/2-118)<.001,"right grid is only two rows high")
local function close(a,b,message) assert(math.abs(a-b)<.001,message) end
local function positions()
    local result={}
    for i=1,12 do
        local button=_G["ActionButton"..i]
        assert(button.point[2]==UIParent and button.point[3]=="CENTER")
        result[i]={button.point[4]*button:GetScale(),button.point[5]*button:GetScale()}
    end
    return result
end
local geometry=GEOMETRY_PATH and assert(io.open(GEOMETRY_PATH,"w"))
local function exportGeometry(object, width, height, kind, fullHeight)
    if not geometry then return end
    local scale=object:GetEffectiveScale()/UIParent:GetEffectiveScale()
    if object.point[3]~="CENTER" then
        local left,bottom,w,h=topRect(object)
        geometry:write(table.concat({width,height,left,bottom,w,h,kind,WeHavePhonesTouchDB.touchScale},"\t"),"\n")
        return
    end
    local x=width/2+object.point[4]*scale
    local y=height/2+object.point[5]*scale
    local h=(fullHeight or object:GetHeight())*scale
    if object.point[1]=="TOPLEFT" then y=y-h end
    geometry:write(table.concat({width,height,x,y,object:GetWidth()*scale,h,kind,WeHavePhonesTouchDB.touchScale},"\t"),"\n")
end
local function checkChatLayout(width,height,aspect)
    local sizeKey=objects.WeHavePhonesTouchChatSize
    local compactX,compactY=ChatFrame1.point[4],ChatFrame1.point[5]
    assert(ChatFrame1:GetHeight()==60 and math.abs(compactY+height*.28)<.001,
        "compact chat sits at the lower left in solo and party layouts")
    assert(sizeKey.visible and chatIcon()=="out" and sizeKey.point[1]=="BOTTOMLEFT"
        and sizeKey.point[2]==ChatFrame1 and sizeKey.point[3]=="TOPRIGHT",
        "the expand key follows compact chat")
    assert(ChatFrame1Tab.mouse==false and ChatFrame2Tab.mouse==false,
        "compact chat tabs take no touches, so none can be switched or pulled out beside the stick")
    local radius=math.min(math.max(height,width/1.59)*(aspect<1.6 and .12 or .13),width*.13)*controls()
    local stickRight=math.max(radius*1.2+width*.025,width*.12)+radius*1.2
    local keyLeft=width/2+compactX+ChatFrame1:GetWidth()+6-10
    assert(keyLeft>stickRight and keyLeft+44<=width,
        "the entire expand touch target clears the native movement hit area and stays on screen")
    local keyBottom=height/2+compactY+22
    for _,object in ipairs({objects.WeHavePhonesTouchPager,ActionButton1,ActionButton2,ActionButton3,ActionButton4,
        ActionButton5,ActionButton6,ActionButton7,ActionButton8,ActionButton9,ActionButton10,ActionButton11,ActionButton12}) do
        local left,bottom,w,h=topRect(object)
        assert(keyLeft+44<=left or left+w<=keyLeft or keyBottom+44<=bottom or bottom+h<=keyBottom,
            "the complete expand target stays clear of "..object:GetName().." at "..width.."x"..height)
    end
    if geometry then
        geometry:write(table.concat({width,height,keyLeft,keyBottom,44,44,"chat-size",WeHavePhonesTouchDB.touchScale},"\t"),"\n")
    end
    sizeKey.scripts.OnClick(sizeKey)
    local readingHeight=ChatFrame1:GetHeight()
    assert(ChatFrame1Tab.mouse==true and ChatFrame2Tab.mouse==true,"expanded chat tabs work as usual")
    assert(readingHeight>60 and math.abs(ChatFrame1.point[4]+ChatFrame1:GetWidth()/2)<.001,
        "expanded chat is taller and horizontally centered")
    local chatTop=height/2+ChatFrame1.point[5]
    assert(chatTop-readingHeight>=height*.30-.001 and chatTop+32<=height*.86,
        "expanded reading leaves room for the top toolbar and lower actions")
    ChatFrameUtil.ActivateChat(ChatFrame1EditBox)
    assert(chatIcon()=="in" and ChatFrame1EditBox.point[1]=="TOP",
        "typing always uses expanded chat")
    ChatFrame1EditBox.scripts.OnKeyDown(ChatFrame1EditBox,"Q")
    assert(not IsMouselooking(),"typed letters never start mouselook")
    ChatFrame1EditBox.scripts.OnKeyDown(ChatFrame1EditBox,"F12")
    assert(IsMouselooking(),"a camera drag steers while chat has the keyboard focus")
    ChatFrame1EditBox.scripts.OnKeyUp(ChatFrame1EditBox,"F12")
    assert(not IsMouselooking(),"ending the camera drag while typing stops mouselook")
    local inputScale=ChatFrame1EditBox:GetEffectiveScale()/UIParent:GetEffectiveScale()
    local inputBottom=height+ChatFrame1EditBox.point[5]*inputScale-ChatFrame1EditBox:GetHeight()*inputScale
    local historyTop=height/2+ChatFrame1.point[5]
    assert(historyTop+32<inputBottom and historyTop-ChatFrame1:GetHeight()>=height*.58-.001,
        "chat tabs and message history fit below the input and above the keyboard")
    -- Small interface sizes leave room for the full eleven rows while typing.
    assert(ChatFrame1:GetHeight()>14 and (ChatFrame1:GetHeight()<readingHeight
        or WeHavePhonesTouchDB.touchScale<1 and ChatFrame1:GetHeight()==readingHeight),
        "typing leaves readable history while reserving space for a tall landscape keyboard at "
            ..width.."x"..height..", history "..ChatFrame1:GetHeight()..", reading "..readingHeight)
    active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
    assert(ChatFrame1EditBox.point[1]=="TOP" and chatIcon()=="in","layout updates preserve expanded typing")
    ChatFrameUtil.DeactivateChat(ChatFrame1EditBox)
    assert(ChatFrame1:GetHeight()==readingHeight and chatIcon()=="in",
        "finishing a message restores the expanded reading area")
    sizeKey.scripts.OnClick(sizeKey)
    assert(ChatFrame1.point[4]==compactX and ChatFrame1.point[5]==compactY and chatIcon()=="out",
        "collapse restores the exact lower-left anchor")
    ChatFrameUtil.ActivateChat(ChatFrame1EditBox)
    assert(chatIcon()=="in","Chat and Reply expand compact chat before typing")
    active.scripts.OnEvent(active,"PLAYER_REGEN_DISABLED")
    assert(ChatFrame1EditBox.visible and ChatFrame1EditBox.point[1]=="TOP" and chatIcon()=="in",
        "combat keeps a message being typed open")
    ChatFrameUtil.DeactivateChat(ChatFrame1EditBox)
    assert(chatIcon()=="out","a message finished after combat starts returns chat to a few rows")
    ChatFrameUtil.ActivateChat(ChatFrame1EditBox)
    sizeKey.scripts.OnClick(sizeKey)
    assert(not ChatFrame1EditBox.visible and ChatFrame1EditBox.point[2]==ChatFrame1
        and ChatFrame1EditBox:GetWidth()==300 and chatIcon()=="out",
        "collapsing while typing ends focus and restores the stock edit box geometry")
end
for _,scale in ipairs(TOUCH_SCALES) do
    WeHavePhonesTouchDB.touchScale=scale
    for _,aspect in ipairs({1,6/5,5/4,4/3,3/2,16/10,16/9,2,19.5/9,21/9,32/9}) do
        local height=768/scale
        local width=height*aspect
        UIParent:SetSize(width,height)
        active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
        local current=positions()
        local pager=objects.WeHavePhonesTouchPager
        local fit=ActionButton1:GetScale()/1.35
        local compact=aspect<1.59
        local pagerScale=pager:GetEffectiveScale()/UIParent:GetEffectiveScale()
        close(pager.point[5]*pagerScale+height/2,compact and 12 or 64*fit,"pager follows the fitted action layout")
        local rectangles={}
        for i=1,12 do
            local x,y=current[i][1]+width/2,current[i][2]+height/2
            local side=36*_G["ActionButton"..i]:GetScale()
            assert(x>=width*.09 and x+side<=width*.91 and y>0 and y+side<height,"actions stay inside thumb rails and screen")
            if compact then assert(x>=width*.54,"compact actions leave the character and self-targeted ground clear") end
            rectangles[#rectangles+1]={x,y,x+side,y+side}
            if compact then assert(y+side<=height*.51,"compact actions stay below the upper camera area")
            elseif i<=8 then assert(y+side<=height*.40,"right actions stay below the camera gesture region")
            else assert(y+side<=height*.28,"middle actions stay below the camera gesture region") end
            exportGeometry(_G["ActionButton"..i],width,height,"action")
        end
        local px=pager.point[4]*pagerScale+width/2
        local py=pager.point[5]*pagerScale+height/2
        rectangles[#rectangles+1]={px,py,px+pager:GetWidth()*pagerScale,py+pager:GetHeight()*pagerScale}
        exportGeometry(pager,width,height,"pager")
        exportGeometry(StanceBar,width,height,"class")
        exportGeometry(PetActionBar,width,height,"class")
        for i,a in ipairs(rectangles) do
            for j=i+1,#rectangles do
                local b=rectangles[j]
                assert(a[3]<=b[1] or b[3]<=a[1] or a[4]<=b[2] or b[4]<=a[2],"action and pager hit regions never overlap")
            end
        end
        assert(StanceBar.point[3]=="CENTER" and PetActionBar.point[3]=="CENTER","class controls have a separate footer")
        local swingScale=SwingTimerMainHandFrame:GetEffectiveScale()/UIParent:GetEffectiveScale()
        assert(swingScale<=.5 and 426*swingScale<=math.min(width*.8,height*16/9)*.18+.01
            and SwingTimerMainHandFrame.point[4]==0,"swing timers shrink where Blizzard stacks them")
        local compactTop=aspect<1.59
        local rail=compactTop and (width-math.min(width*.8,height*16/9))/2 or 0
        local zoneLeft=width-(.312+math.max(.42,math.min(.75,aspect-1.1)))*height
        local ml,mb,mw,mh=topRect(MinimapCluster)
        assert(math.abs(ml+mw-(width-rail))<.01 and mw<=height*.30+.01 and mh<=height*.30+.01,
            "the minimap fits its square, out of the rail on narrower games")
        local pl,pb,pw,ph=topRect(PlayerFrame)
        local tl,tb,tw,th=topRect(TargetFrame)
        assert(pl<1 and math.abs(tl-(pl+pw+1*(pw/232)))<1 and math.abs(pb-tb-4*pw/232)<.01,"player and target frames keep their stock order")
        assert(PlayerFrame.point[5]==0 and TargetFrame.point[5]==-4 and TargetFrame.point[4]==232,
            "unit frames keep their own anchors and only change size")
        assert(tl+tw<=(compactTop and ml or zoneLeft)+.01 or tw<=232*.4+.01,"the target frame stays left of the toolbar zone and minimap")
        for _,name in ipairs({"BuffFrame","DebuffFrame"}) do
            local al,ab,aw,ah=topRect(_G[name])
            if compactTop then assert(al+aw<=width-math.max(rail,width*.16)+.01 and ab+ah<=mb+.01,"narrower games show auras under the minimap")
            else assert(ab+ah<=height*(1-.14*controls())+.01 and al+aw<=width-.30*height+.01,"wide games show auras under the toolbar band") end
            exportGeometry(_G[name],width,height,"aura")
        end
        if not compactTop then
            local wl,wb,ww,wh=topRect(UIWidgetTopCenterContainerFrame)
            assert(wb+wh<=height*(1-.14*controls())+.01,"top-center widgets start below the toolbar band")
            exportGeometry(UIWidgetTopCenterContainerFrame,width,height,"widget")
        end
        exportGeometry(MinimapCluster,width,height,"minimap")
        exportGeometry(PlayerFrame,width,height,"unit")
        exportGeometry(TargetFrame,width,height,"unit")
        assert(StatusTrackingBarManager.point[3]=="BOTTOM","experience stays below the class footer")
        for i=1,4 do PartyFrame["MemberFrame"..i]:Show() end
        active.scripts.OnEvent(active,"GROUP_ROSTER_UPDATE")
        local lastRight=0
        for i=1,4 do
            local member=PartyFrame["MemberFrame"..i]
            local s=member:GetEffectiveScale()/UIParent:GetEffectiveScale()
            local x=width/2+member.point[4]*s
            local top=height/2+member.point[5]*s
            assert(member:GetParent()==PartyFrame and member.point[3]=="CENTER", "party targeting stays on the stock unit frames")
            assert(x>=lastRight and x+128*s<=width*.80,"party members stay separate and clear of the minimap")
            assert(height-top>=height*.179 and top-104*s>=height*.694,"party pets and auras stay above chat and movement")
            exportGeometry(member,width,height,"party",104)
            lastRight=x+128*s
        end
        local chatBottom=height/2+ChatFrame1.point[5]-ChatFrame1:GetHeight()
        assert(ChatFrame1.point[1]=="TOPLEFT" and ChatFrame1.point[3]=="CENTER" and chatBottom>0,
            "group chat stays on screen at the lower left")
        local chatTop=height/2+ChatFrame1.point[5]
        local chatButtonsTop=chatBottom+ChatFrame1ButtonFrame:GetHeight()*ChatFrame1ButtonFrame:GetEffectiveScale()/UIParent:GetEffectiveScale()
        assert(chatTop+32<=height*.694 and chatButtonsTop<=chatTop+32.01,
            "chat tabs and the complete stock button column stay below party pets and auras")
        ChatFrame1ButtonFrame:SetHeight(220)
        ChatFrame1ButtonFrame:Layout()
        assert(chatBottom+220*ChatFrame1ButtonFrame:GetEffectiveScale()/UIParent:GetEffectiveScale()<=height*.694,
            "late chat utility buttons cannot grow into party controls")
        ChatFrame1ButtonFrame:SetHeight(184)
        checkChatLayout(width,height,aspect)
        PartyFrame:Layout()
        assert(PartyFrame.MemberFrame1.point[3]=="CENTER","stock party layout updates cannot cover the movement stick")
        for i=1,4 do PartyFrame["MemberFrame"..i]:Hide() end
        active.scripts.OnEvent(active,"GROUP_ROSTER_UPDATE")
        checkChatLayout(width,height,aspect)
    end
end
-- The action wheel on Action Bars 6 to 8, on every game shape.
for _,name in ipairs({"MultiBar5","MultiBar6","MultiBar7"}) do
    local object=CreateFrame("Frame",name,UIParent)
    object:SetSize(500,40)
    object:SetPoint("BOTTOM",UIParent,"BOTTOM",0,200)
    object:Show()
end
-- Retail's main bar takes the mouse over its area at a high frame level.
ActionButton1:SetFrameLevel(50)
boot(true,nil,true)
local wheel=objects.WeHavePhonesTouchWheel
local slots={}
for i=1,9 do slots[i]=objects["WeHavePhonesTouchWheelSlot"..i] end
assert(wheel and slots[9] and slots[1].template=="ActionBarButtonTemplate","the wheel uses Blizzard's action buttons")
for i=1,9 do assert(slots[i].action==144+i and slots[i].type2=="" and slots[i].showgrid==1,"ring 1 shows slots 145 to 153") end
assert(held["SHIFT-F10"]=="WeHavePhonesTouchWheelNext" and held["SHIFT-F11"]=="WeHavePhonesTouchWheelPrevious",
    "swipes reach the secure ring buttons through session bindings")
assert(not MultiBar5.visible and not MultiBar6.visible and not MultiBar7.visible,"Action Bars 6 to 8 do not repeat the wheel")
assert(MultiBar5:GetParent()==objects.WeHavePhonesTouchPark and MultiBar7:GetParent()==objects.WeHavePhonesTouchPark,
    "Action Bars 6 to 8 stay out of sight when a stance change shows them")
assert(wheel.visible and not ActionButton1.visible and not ActionButton12.visible and not objects.WeHavePhonesTouchPager.visible,
    "the wheel replaces the stock grid and its page switcher")
local function wheelRect(object)
    local left,bottom,w,h=topRect(object)
    return {left,bottom,left+w,bottom+h}
end
for _,scale in ipairs(TOUCH_SCALES) do
    WeHavePhonesTouchDB.touchScale=scale
    for _,aspect in ipairs({1,4/3,3/2,16/10,16/9,2,19.5/9,21/9,32/9}) do
        local height=768/scale
        local width=height*aspect
        UIParent:SetSize(width,height)
        for _,forms in ipairs({2,6}) do
        setForms(forms)
        active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
        -- Tablet shapes show the wheel too. Below 5:4 it shrinks with the game's width.
        local wscale=math.min(1,aspect/1.25)
        do
            assert(wheel.visible and not ActionButton1.visible,"every game shape shows the wheel")
            assert(wheel:GetFrameLevel()>50,"the wheel and its hub stack above the stock action bar, which takes the mouse")
            local rects={wheelRect(objects.WeHavePhonesTouchWheelHub)}
            local hubRect=rects[1]
            close(hubRect[3]-hubRect[1],height*.107*controls()*wscale,"the hub matches the native keys on a 16:9 game")
            for i=1,9 do
                local r=wheelRect(slots[i])
                close(r[3]-r[1],height*.10*controls()*wscale,"slots are a tenth of the game's height at the default size")
                assert(r[1]>=0 and r[3]<=width and r[2]>=0 and r[4]<=height*.5,"the wheel stays in the lower right of the screen")
                rects[#rects+1]=r
            end
            for i,a in ipairs(rects) do
                for j=i+1,#rects do
                    local b=rects[j]
                    assert(a[3]<=b[1] or b[3]<=a[1] or a[4]<=b[2] or b[4]<=a[2],"wheel slots and hub never overlap")
                end
            end
            for i=2,#rects do
                local r,m=rects[i],height*.015*wscale
                assert(hubRect[3]+m<=r[1] or r[3]+m<=hubRect[1] or hubRect[4]+m<=r[2] or r[4]+m<=hubRect[2],
                    "the hub key sits close to the slots without crowding them")
            end
            for _,bar in ipairs({StanceBar,PetActionBar}) do
                local l,b,w,h=topRect(bar)
                for _,r in ipairs(rects) do
                    assert(l+w<=r[1] or r[3]<=l or b+h<=r[2] or r[4]<=b,"class controls end before the wheel")
                end
            end
            -- Stances and forms sit right of the wheel's touch area, under Jump, on the hub's line.
            -- The hub key sits up the arcs from the wheel's center.
            local hubX,hubY=objects.WeHavePhonesTouchWheelHub.point[4]*objects.WeHavePhonesTouchWheelHub:GetScale()+.04*height*controls()*wscale,
                objects.WeHavePhonesTouchWheelHub.point[5]*objects.WeHavePhonesTouchWheelHub:GetScale()-.069*height*controls()*wscale
            if aspect<=2.4 then
                assert(StanceBar.point[3]=="BOTTOMLEFT" and PetActionBar.point[3]=="CENTER","only the stance bar leaves the footer")
                local barLeft,barBottom,_,barHeight=topRect(StanceBar)
                local low,high,rows=math.huge,-math.huge,{}
                for i=1,forms do
                    local container=stanceContainers[i]
                    local s=container:GetEffectiveScale()/UIParent:GetEffectiveScale()
                    assert(container.point[2]==StanceBar and container.point[1]=="TOPLEFT")
                    local l=barLeft+container.point[4]*s
                    local top=barBottom+barHeight+container.point[5]*s
                    local w=container:GetWidth()*s
                    assert(w<=height*.07*controls()*wscale+.01,"stance buttons are smaller than wheel slots")
                    assert(l>=hubX+.125*height*controls()*wscale and l+w<=width and top-w>=0,"stances fill the lower right corner")
                    for _,r in ipairs(rects) do
                        assert(l+w<=r[1] or r[3]<=l or top<=r[2] or r[4]<=top-w,"stances stay clear of the wheel")
                    end
                    low,high=math.min(low,top-w),math.max(high,top)
                    rows[top]=true
                    if geometry then geometry:write(table.concat({width,height,l,top-w,w,w,"class",WeHavePhonesTouchDB.touchScale},"\t"),"\n") end
                end
                local count=0 for _ in pairs(rows) do count=count+1 end
                assert(count==(forms<=3 and 1 or 2),"up to three stances in a row, more in two rows")
                assert(high-low<=height*.12*controls()*wscale+.01,"stances stay under Jump")
                close((high+low)/2,hubY,"stances line up with the hub")
            else assert(StanceBar.point[3]=="CENTER","stances stay in the footer when Jump covers the corner") end
            for i=1,9 do exportGeometry(slots[i],width,height,"wheel") end
            exportGeometry(objects.WeHavePhonesTouchWheelHub,width,height,"wheel")
        end
        end
    end
end
setForms(2)
WeHavePhonesTouchDB.touchScale=1.5
UIParent:SetSize(1600,900)
active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
-- Rings change in combat through the secure handlers only.
combat=true
secureClick(objects.WeHavePhonesTouchWheelNext,"LeftButton",true)
assert(wheel.ring==nil or wheel.ring==1,"a ring changes once per key, on release")
secureClick(objects.WeHavePhonesTouchWheelNext,"LeftButton",false)
for i=1,9 do assert(slots[i].action==153+i,"ring 2 shows slots 154 to 162 in combat") end
assert(objects.WeHavePhonesTouchWheelHub.text=="2" and WeHavePhonesTouchDB.wheelRing==2,"the hub shows the ring")
secureClick(objects.WeHavePhonesTouchWheelPrevious,"LeftButton",false)
secureClick(objects.WeHavePhonesTouchWheelPrevious,"LeftButton",false)
for i=1,9 do assert(slots[i].action==171+i,"previous from ring 1 wraps to ring 4, slots 172 to 180") end
secureClick(objects.WeHavePhonesTouchWheelHub,"RightButton",false)
assert(slots[1].action==172,"a hold on the hub does not change ring")
secureClick(objects.WeHavePhonesTouchWheelHub,"LeftButton",false)
assert(slots[1].action==145,"a tap on the hub moves to the next ring")
setSpecialBar(true)
assert(not wheel.visible and ActionButton1.visible and objects.WeHavePhonesTouchPager.visible,
    "vehicles and possession get the stock main bar back, in combat")
setSpecialBar(false)
assert(wheel.visible and not ActionButton1.visible,"the wheel returns after a vehicle")
local beforeWheelNotice=notices
menuChord("CTRL-F12")
assert(notices==beforeWheelNotice+1 and wheel.visible,"the wheel switch waits for combat to end")
combat=false
active.scripts.OnEvent(active,"PLAYER_REGEN_ENABLED")
assert(not wheel.visible and ActionButton1.visible and objects.WeHavePhonesTouchPager.visible,"switching the wheel off returns the stock grid")
assert(MultiBar5.visible and MultiBar7.visible,"switching the wheel off returns Action Bars 6 to 8")
assert(MultiBar5:GetParent()==UIParent and MultiBar7:GetParent()==UIParent,"switching the wheel off returns Action Bars 6 to 8 to their parent")
for i=1,6 do
    assert(stanceContainers[i].point[2]==StanceBar and stanceContainers[i].point[4]==(i-1)*33 and stanceContainers[i].point[5]==0,
        "switching the wheel off returns Blizzard's stance layout")
end
menuChord("CTRL-F11")
assert(wheel.visible and not ActionButton1.visible and not MultiBar6.visible,"the wheel can return in the same session")
edit(slots[3])
assert(objects.WeHavePhonesTouchEditor.visible and objects.WeHavePhonesTouchEditor.title.text=="Choose action for slot 147",
    "holding a wheel slot edits that slot")
assert(not objects.WeHavePhonesTouchChoice1.check.visible,"with the wheel on, actions only on the hidden main bar are not marked")
actions[156]={"spell",103}
objects.WeHavePhonesTouchEditor:Hide()
edit(slots[3])
assert(objects.WeHavePhonesTouchChoice2.check.visible and objects.WeHavePhonesTouchChoice2.place.text=="Ring 2",
    "with the wheel on, the picker names the ring an action is on")
actions[156]=nil
objects.WeHavePhonesTouchEditor:Hide()
boot(true,nil,true)
assert(objects.WeHavePhonesTouchWheelSlot1.action==145 and objects.WeHavePhonesTouchWheelHub.text=="1",
    "the ring in use is kept for the next login")
-- Ring 1 changes with the stance or form, like the stock main bar. Other rings stay.
local wheelSlot=objects.WeHavePhonesTouchWheelSlot1
setBonusBar(2)
assert(wheelSlot.action==25 and objects.WeHavePhonesTouchWheelSlot9.action==33,"a stance gives Ring 1 its own page on Action Bar 4")
setBonusBar(1)
assert(wheelSlot.action==49 and objects.WeHavePhonesTouchWheelSlot9.action==57,"the first stance page is on Action Bar 3")
setBonusBar(4)
local fourth={}
for i=1,9 do fourth[i]=objects["WeHavePhonesTouchWheelSlot"..i].action end
assert(table.concat(fourth,",")=="58,59,60,34,35,36,46,47,48","the fourth stance page takes the last three slots of Action Bars 3 to 5")
for _,action in ipairs(fourth) do assert(action<73 or action>120,"Ring 1 never uses the main bar's stance pages") end
combat=true
setBonusBar(3)
assert(wheelSlot.action==37,"Ring 1 changes stance in combat too")
secureClick(objects.WeHavePhonesTouchWheelNext,"LeftButton",false)
assert(wheelSlot.action==154 and objects.WeHavePhonesTouchWheelHub.text=="2","the other rings stay the same in a stance")
secureClick(objects.WeHavePhonesTouchWheelPrevious,"LeftButton",false)
assert(wheelSlot.action==37,"Ring 1 returns on the stance's page")
setBonusBar(0)
assert(wheelSlot.action==145 and objects.WeHavePhonesTouchWheelHub.text=="1","leaving the stance returns Ring 1")
combat=false
setBonusBar(1)
actions[49]={"spell",103}
edit(objects.WeHavePhonesTouchWheelSlot3)
assert(objects.WeHavePhonesTouchEditor.title.text=="Choose action for slot 51","holding a slot edits the stance's own slot")
assert(objects.WeHavePhonesTouchChoice2.check.visible and objects.WeHavePhonesTouchChoice2.place.text=="Ring 1",
    "the picker names Ring 1 for the stance's page")
objects.WeHavePhonesTouchEditor:Hide()
actions[49]=nil
setBonusBar(0)
local function checkWheelPosition(x, y)
    local slot=objects.WeHavePhonesTouchWheelSlot5
    local left,bottom,w,h=topRect(slot)
    local unit=UIParent:GetHeight()*controls()
    close(left+w/2, x*UIParent:GetWidth()-.32*unit,"the outer slot follows the horizontal hub position")
    close(bottom+h/2, (1-y)*UIParent:GetHeight(),"the outer slot follows the vertical hub position")
    close(w, .10*unit,"moving the wheel keeps the selected size")
end
boot(true,1.5,true,19,.48,.62)
checkWheelPosition(.48,.62)
do
    -- Windows gives the overlay's density. By default its keys match a phone's and the wheel keeps
    -- its size. A smaller density set by hand shrinks the wheel's slots to its 48 dp thumb keys.
    local savedWidth,savedHeight=UIParent:GetWidth(),UIParent:GetHeight()
    for _,case in ipairs({{2360,1640,0},{2360,1640,1.5},{2560,1440,0},{2560,1440,2.13},{1024,768,0},{1024,768,1},{2400,1080,2.75},{3840,2160,0}}) do
        local pw,ph,density=case[1],case[2],case[3]
        function GetPhysicalScreenSize() return pw,ph end
        UIParent:SetSize(768/1.5*pw/ph,768/1.5)
        boot(true,1.5,true,19,nil,nil,density)
        local d=density>0 and density or math.max(1,ph/411)
        local narrow=math.min(1,pw/ph/1.25)
        local thumb=math.min(48*d,ph*.115,pw*.095)
        local expected=math.min(thumb,.10*ph*narrow)*controls()
        local _,_,w=topRect(objects.WeHavePhonesTouchWheelSlot5)
        close(w*ph/UIParent:GetHeight(),expected,"the wheel's slots match the thumb keys at "..pw.."x"..ph)
        if density==0 then close(w*ph/UIParent:GetHeight(),.10*ph*narrow*controls(),"the default density keeps the full wheel") end
        local l,b,hw,hh=topRect(objects.WeHavePhonesTouchWheelHub)
        assert(l>=0 and l+hw<=UIParent:GetWidth() and b>=0,"the smaller wheel stays on the screen")
    end
    GetPhysicalScreenSize=nil
    -- The Windows app asks for controls that shrink with the interface size one to one.
    for _,scale in ipairs(TOUCH_SCALES) do
        boot(true,scale,true,19,nil,nil,nil,true)
        assert(WeHavePhonesTouchDB.touchScale==scale)
        local _,_,w=topRect(objects.WeHavePhonesTouchWheelSlot5)
        local narrow=math.min(1,UIParent:GetWidth()/UIParent:GetHeight()/1.25)
        close(w,.10*UIParent:GetHeight()*math.min(scale/1.5,.5+scale/3)*narrow,"the wheel shrinks with the interface size one to one at "..scale)
    end
    boot(true,1.5,true,19)
    WeHavePhonesTouchDB.touchScale=1.5
    UIParent:SetSize(savedWidth,savedHeight)
    boot(true,1.5,true,19,.48,.62)
    checkWheelPosition(.48,.62)
end
function GetCursorPosition()
    local scale=UIParent:GetEffectiveScale()
    return .63*UIParent:GetWidth()*scale, .28*UIParent:GetHeight()*scale
end
combat=true
menuChord("CTRL-SHIFT-END")
checkWheelPosition(.48,.62)
combat=false
active.scripts.OnEvent(active,"PLAYER_REGEN_ENABLED")
checkWheelPosition(.63,.72)
boot(true,1.5,true,19,.48,.62)
checkWheelPosition(.63,.72)
menuChord("SHIFT-F6")
checkWheelPosition(.63,.72)
menuChord("CTRL-SHIFT-DELETE")
assert(WeHavePhonesTouchWheelLayout.x==nil and WeHavePhonesTouchWheelLayout.y==nil,"reset removes the position override")
menuChord("CTRL-SHIFT-END")
boot(true,1.5,true,20,.52,.66)
checkWheelPosition(.52,.66)
-- The extra action bar: Action Bar 2 with the wheel, between compact chat and the wheel, below the camera.
do
    local savedWidth,savedHeight=UIParent:GetWidth(),UIParent:GetHeight()
    boot(true,1.5,true,21)
    assert(not objects.WeHavePhonesTouchExtraBar.visible,"the extra bar is off unless the app asks for it")
    boot(true,1.5,true,21,nil,nil,nil,nil,true)
    local bar=objects.WeHavePhonesTouchExtraBar
    assert(bar.visible,"the extra bar shows with the wheel when the app asks for it")
    UIParent:SetSize(768/1.5*4/3,768/1.5)
    active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
    assert(not bar.visible,"a nearly square game has no room for the extra bar")
    for _,aspect in ipairs({3/2,16/10,16/9,2,19.5/9,21/9,32/9}) do
        UIParent:SetSize(768/1.5*aspect,768/1.5)
        active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
        local width,height=UIParent:GetWidth(),UIParent:GetHeight()
        assert(bar.visible,"the extra bar fits at "..aspect)
        local _,castBottom=topRect(CastingBarFrame)
        local others={wheelRect(objects.WeHavePhonesTouchWheelHub)}
        for i=1,9 do others[#others+1]=wheelRect(objects["WeHavePhonesTouchWheelSlot"..i]) end
        local placed,rows,barTop={},{},0
        for i=1,12 do
            local slot=objects["WeHavePhonesTouchExtraSlot"..i]
            assert(slot.action==60+i and slot.template=="ActionBarButtonTemplate" and slot.type2=="","the extra bar holds Action Bar 2")
            local r=wheelRect(slot)
            assert(r[1]>=0 and r[3]<=width and r[2]>=0 and r[4]<=height*.28,"the extra bar stays below the camera area at "..aspect)
            barTop=math.max(barTop,r[4])
            for _,o in ipairs(others) do
                assert(r[3]<=o[1] or o[3]<=r[1] or r[4]<=o[2] or o[4]<=r[2],"the extra bar never covers the wheel at "..aspect)
            end
            for _,o in ipairs(placed) do
                assert(r[3]<=o[1] or o[3]<=r[1] or r[4]<=o[2] or o[4]<=r[2],"extra bar slots never overlap")
            end
            placed[#placed+1]=r
            rows[math.floor(r[2]+.5)]=true
        end
        close(castBottom-barTop,14,"the casting bar sits just above the highest extra slot at "..aspect)
        local count=0
        for _ in pairs(rows) do count=count+1 end
        assert(count>=1 and count<=3,"the extra bar takes one to three rows")
        local slotWidth=others[2][3]-others[2][1]
        assert(placed[1][3]-placed[1][1]>=slotWidth*.5-.01,"extra bar buttons are at least half a wheel slot at "..aspect)
    end
    UIParent:SetSize(768/1.5*16/9,768/1.5)
    active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
    actions[61]={"spell",103}
    edit(objects.WeHavePhonesTouchWheelSlot3)
    assert(objects.WeHavePhonesTouchChoice2.check.visible and objects.WeHavePhonesTouchChoice2.place.text=="Extra bar",
        "the picker names the extra bar")
    objects.WeHavePhonesTouchEditor:Hide()
    actions[61]=nil
    local _,castBottom=topRect(CastingBarFrame)
    objects.WeHavePhonesTouchChatSize.scripts.OnClick()
    menuChord("CTRL-SHIFT-PAGEDOWN")
    assert(not bar.visible,"the menu hides the extra bar")
    close(select(2,topRect(CastingBarFrame)),castBottom,"the cast bar stays in place while toggling the extra bar with chat expanded")
    objects.WeHavePhonesTouchChatSize.scripts.OnClick()
    combat=true
    menuChord("CTRL-SHIFT-PAGEUP")
    assert(not bar.visible,"the extra bar waits for the end of combat")
    combat=false
    active.scripts.OnEvent(active,"PLAYER_REGEN_ENABLED")
    assert(bar.visible,"the extra bar shows after combat")
    menuChord("CTRL-F12")
    assert(not objects.WeHavePhonesTouchWheel.visible and bar:GetParent()==objects.WeHavePhonesTouchWheel and ActionButton1.visible,
        "the extra bar hides with the wheel")
    close(select(2,topRect(CastingBarFrame)),castBottom,"the cast bar stays up with the wheel off")
    boot(true,1.5,true,21,.52,.66,nil,nil,true)
    assert(not objects.WeHavePhonesTouchWheel.visible,"a reload preserves the wheel being switched off")
    menuChord("CTRL-F11")
    menuChord("CTRL-SHIFT-PAGEDOWN")
    boot(true,1.5,true,21,.52,.66,nil,nil,true)
    assert(objects.WeHavePhonesTouchWheel.visible and not objects.WeHavePhonesTouchExtraBar.visible,
        "a reload preserves the live extra bar setting")
    menuChord("CTRL-SHIFT-PAGEUP")
    boot(true,1.5,true,21,.52,.66,nil,nil,false)
    assert(objects.WeHavePhonesTouchExtraBar.visible,"a reload keeps the extra bar enabled")
    boot(true,1.5,true,22,.52,.66,nil,nil,false)
    assert(not objects.WeHavePhonesTouchExtraBar.visible,"a new app launch uses the app's extra bar setting")
    UIParent:SetSize(savedWidth,savedHeight)
    boot(true,1.5,true,19,.52,.66)
end
boot(true)
assert(ActionButton1.visible and MultiBar5.visible,"a launch without the wheel uses the stock grid")
if geometry then geometry:close() end
UIParent_ManageFramePositions()
assert(StanceBar.point[3]=="CENTER" and PetActionBar.point[3]=="CENTER","late stock frame management preserves class controls")
WeHavePhonesTouchDB.touchScale=1.5
UIParent:SetSize(1600,900)
active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
local panelSizes={CharacterFrame={384,512},SpellBookFrame={WOW_PROJECT_ID==19 and 650 or 384,512},QuestLogFrame={384,512},
    MerchantFrame={384,512},BankFrame={384,512},MailFrame={384,512},TradeFrame={384,512},
    AuctionFrame={840,512},TradeSkillFrame={384,512},CraftFrame={384,512},
    GossipFrame={384,512},QuestFrame={384,512},ClassTrainerFrame={384,512},
    WorldMapFrame={1024,768},LootFrame={256,300},TaxiFrame={384,512},
    PlayerTalentFrame={640,512},MacroFrame={720,512},FriendsFrame={384,512},PVPFrame={384,512},
    InspectFrame={384,512},DressUpFrame={384,512},PetStableFrame={384,512},ItemTextFrame={384,512},StackSplitFrame={200,100}}
for name,size in pairs(panelSizes) do
    local object=CreateFrame("Frame",name,UIParent)
    object:SetSize(unpack(size))
    object:SetPoint("TOPLEFT",UIParent,"TOPLEFT",10,-10)
    if name=="WorldMapFrame" then object.ignoreParentScale=true end
end
for i=1,12 do
    local object=_G["ContainerFrame"..i] or CreateFrame("Frame","ContainerFrame"..i,UIParent)
    object:SetSize(192,300+(i%3)*60)
    object.id=i-1
    object:SetPoint("BOTTOMRIGHT",UIParent,"BOTTOMRIGHT",0,0)
end
local function closeWorkspace()
    for name in pairs(panelSizes) do _G[name]:Hide() end
    for i=1,12 do _G["ContainerFrame"..i]:Hide() end
    ContainerFrame1.bags={}
    UpdateContainerFrameAnchors()
end
local function checkWorkspace(panelNames,bagCount)
    closeWorkspace()
    local visible={}
    for _,name in ipairs(panelNames) do _G[name]:Show() visible[#visible+1]=_G[name] end
    for i=1,bagCount do
        local object=_G["ContainerFrame"..i]
        object:Show()
        ContainerFrame1.bags[i]=object:GetName()
        visible[#visible+1]=object
    end
    UpdateContainerFrameAnchors()
    local rectangles={}
    for _,object in ipairs(visible) do
        local s=object:GetEffectiveScale()/UIParent:GetEffectiveScale()
        assert(object.point[3]=="CENTER" and s>0 and s<=1.001,"stock workspace panels are fitted without reparenting")
        local left=UIParent:GetWidth()/2+object.point[4]*s
        local top=UIParent:GetHeight()/2+object.point[5]*s
        local right,bottom=left+object:GetWidth()*s,top-object:GetHeight()*s
        if object==SpellBookFrame then right,bottom=right+48*s,bottom-36*s end
        assert(left>=-0.001 and right<=UIParent:GetWidth()+.001 and bottom>=UIParent:GetHeight()*.019,
            "all menu controls remain on screen")
        assert(top<=UIParent:GetHeight()*.801,"large windows stay below the native utility toolbar")
        rectangles[#rectangles+1]={left,bottom,right,top}
    end
    for i,a in ipairs(rectangles) do
        for j=i+1,#rectangles do
            local b=rectangles[j]
            assert(a[3]<=b[1]+.001 or b[3]<=a[1]+.001 or a[4]<=b[2]+.001 or b[4]<=a[2]+.001,
                "stock windows and bags never overlap their transfer destinations")
        end
    end
end
local workspaceScenarios=0
for _,scale in ipairs(TOUCH_SCALES) do
    WeHavePhonesTouchDB.touchScale=scale
    for _,aspect in ipairs({1,6/5,5/4,4/3,3/2,16/10,16/9,2,19.5/9,21/9,32/9}) do
        UIParent:SetSize(768/scale*aspect,768/scale)
        active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
        for name in pairs(panelSizes) do checkWorkspace({name},0) workspaceScenarios=workspaceScenarios+1 end
        for _,name in ipairs({"CharacterFrame","MerchantFrame","MailFrame","TradeFrame","AuctionFrame","TradeSkillFrame","CraftFrame","DressUpFrame","StackSplitFrame"}) do
            checkWorkspace({name},5)
            workspaceScenarios=workspaceScenarios+1
        end
        checkWorkspace({},5)
        checkWorkspace({"BankFrame"},12)
        checkWorkspace({"CharacterFrame","SpellBookFrame"},0)
        workspaceScenarios=workspaceScenarios+3
    end
end
closeWorkspace()
for name in pairs(panelSizes) do
    assert(_G[name]:GetScale()==1 and _G[name].point[3]=="TOPLEFT","closing restores stock panel scale and anchors")
end
WeHavePhonesTouchDB.touchScale=1.5
UIParent:SetSize(1600,900)
active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
local originalBagSlots=C_Container.GetContainerNumSlots
C_Container.GetContainerNumSlots=function() return 8 end
OpenAllBags()
assert(objects.WeHavePhonesTouchInventory.visible and #ContainerFrame1.bags==5,"inventory navigation appears with the stock bags")
cursor={"item",900}
objects.WeHavePhonesTouchBag2.scripts.OnClick()
assert(objects.WeHavePhonesTouchBag2.active and not objects.WeHavePhonesTouchAllBags.active,"the open bag page is highlighted")
assert(#ContainerFrame1.bags==1 and ContainerFrame3.visible and not ContainerFrame1.visible
    and cursor[2]==900,"bag pages retain a carried item without using or discarding it")
assert(ContainerFrame3:GetScale()==1,"a single bag uses full-size item controls when it fits")
objects.WeHavePhonesTouchAllBags.scripts.OnClick()
assert(#ContainerFrame1.bags==5 and cursor[2]==900,"All reopens every player bag after selecting one page")
KEYRING_CONTAINER=-2
local keyring=CreateFrame("Frame","TouchFixtureKeyring",UIParent)
keyring.id=-2
keyring:SetSize(192,256)
function CloseBag(id)
    if id==KEYRING_CONTAINER then
        keyring:Hide()
        for i=#ContainerFrame1.bags,1,-1 do
            if ContainerFrame1.bags[i]==keyring:GetName() then table.remove(ContainerFrame1.bags,i) end
        end
    end
end
function ToggleBag(id)
    assert(id==KEYRING_CONTAINER)
    keyring:Show()
    ContainerFrame1.bags[#ContainerFrame1.bags+1]=keyring:GetName()
    UpdateContainerFrameAnchors()
end
UpdateContainerFrameAnchors()
assert(objects.WeHavePhonesTouchKeys.visible,"Classic keyring access remains available beside inventory pages")
objects.WeHavePhonesTouchKeys.scripts.OnClick()
assert(keyring.visible and #ContainerFrame1.bags==1 and cursor[2]==900,"the keyring uses its stock bag behavior without clearing a carried item")
assert(objects.WeHavePhonesTouchKeys.active and not objects.WeHavePhonesTouchBag2.active,"Keys shows as the current page")
objects.WeHavePhonesTouchAllBags.scripts.OnClick()
assert(not keyring.visible and #ContainerFrame1.bags==5,"All closes the keyring and restores player bags")
assert(objects.WeHavePhonesTouchAllBags.active and not objects.WeHavePhonesTouchKeys.active,"All is highlighted with every bag open")
BankFrame:Show()
UpdateContainerFrameAnchors()
assert(objects.WeHavePhonesTouchBankBag5.visible and objects.WeHavePhonesTouchBankBag5.enabled,"bank bag navigation is available only at the bank")
objects.WeHavePhonesTouchBankBag5.scripts.OnClick()
assert(#ContainerFrame1.bags==1 and ContainerFrame6.visible and BankFrame.visible and cursor[2]==900,
    "bank pages keep the bank destination and carried item intact")
cursor=nil
closeWorkspace()
assert(not objects.WeHavePhonesTouchInventory.visible,"inventory navigation cannot block other windows after bags close")
C_Container.GetContainerNumSlots=originalBagSlots
pageClick("WeHavePhonesTouchPage1")
assert(actionPage==6 and objects.WeHavePhonesTouchPager.label.text=="6","previous wraps and shows only the page number")
assert(objects.WeHavePhonesTouchPager.dots[6].color[1]==.46 and objects.WeHavePhonesTouchPager.dots[1].color[1]==.55,
    "six page dots show which page is in use")
pageClick("WeHavePhonesTouchPage2")
assert(actionPage==1,"next wraps back to page one")
ChatFrame1:ApplySystemAnchor()
assert(ChatFrame1.point[3]=="CENTER" and ChatFrame1.detached, "late Edit Mode changes cannot move chat over the controls")
ChatFrame1:SetPoint("BOTTOMLEFT", UIParent, "BOTTOMLEFT", 0, 0)
assert(ChatFrame1.point[3]=="CENTER", "panel-driven anchor changes cannot cover the joystick")
-- Chat moved or resized in Edit Mode keeps that place. The large view returns there.
local chatDefault=false
function ChatFrame1:IsInitialized() return true end
function ChatFrame1:IsInDefaultPosition() return chatDefault end
ChatFrame1:SetPoint("BOTTOMLEFT",UIParent,"BOTTOMLEFT",30,200)
ChatFrame1:SetSize(400,300)
assert(ChatFrame1.point[1]=="BOTTOMLEFT" and ChatFrame1.point[5]==200 and ChatFrame1:GetHeight()==300,
    "chat moved and resized in Edit Mode keeps that place and size")
assert(ChatFrame1Tab.mouse==true,"tabs of chat placed in Edit Mode work as usual")
local chatKey=objects.WeHavePhonesTouchChatSize
chatKey.scripts.OnClick(chatKey)
assert(ChatFrame1.point[3]=="CENTER","the chat key still opens the large view")
chatKey.scripts.OnClick(chatKey)
assert(ChatFrame1.point[1]=="BOTTOMLEFT" and ChatFrame1.point[5]==200 and ChatFrame1:GetHeight()==300,
    "closing the large view returns chat to its Edit Mode place")
assert(WeHavePhonesTouchDB.chat.edit.point=="BOTTOMLEFT" and WeHavePhonesTouchDB.chat.edit.height==300,
    "turning touch off leaves chat at its Edit Mode place")
chatDefault=true
ChatFrame1:SetPoint("BOTTOMLEFT",UIParent,"BOTTOMLEFT",0,0)
assert(ChatFrame1.point[3]=="CENTER" and not WeHavePhonesTouchDB.chat.edit,
    "chat reset in Edit Mode returns to the touch corner, and touch off restores the default place")
ChatFrame1.IsInitialized,ChatFrame1.IsInDefaultPosition=nil,nil
ActionButton1:SetTooltip()
assert(not GameTooltip.visible,"casting leaves no persistent hotbar tooltip")
ActionButton1:SetTooltip()
assert(not GameTooltip.visible,"cooldown refreshes cannot bring the cast tooltip back")
menuChord("SHIFT-F8")
ActionButton1:SetTooltip()
assert(GameTooltip.visible,"Inspect enables hotbar spell descriptions")
assert(GameTooltip.point[2]==ChatFrame1 and GameTooltip.point[3]=="BOTTOMLEFT","action tooltips cover the chat area")
assert(GameTooltip.anchor=="ANCHOR_NONE" and GameTooltip.contents=="Action 1" and GameTooltip.owner==ActionButton1,
    "tooltip relocation preserves the action text and owner")
menuChord("SHIFT-F9")
assert(not GameTooltip.visible,"leaving Inspect dismisses the current hotbar tooltip immediately")
GameTooltip.owner=CharacterFrame
GameTooltip:Show()
menuChord("SHIFT-F9")
assert(GameTooltip.visible,"hotbar tooltip suppression leaves inventory and world tooltips available")
do
    local button = ActionButton1
    button:SetHighlightTexture("test")
    local highlight = button:GetHighlightTexture()
    highlight:SetAlpha(.7)
    button.scripts.OnMouseUp(button, "LeftButton")
    button.scripts.OnMouseUp(button, "LeftButton")
    assert(highlight:GetAlpha()==0 and GameTooltip.visible, "repeated taps clear only the action highlight")
    button.scripts.OnLeave(button)
    assert(highlight:GetAlpha()==.7, "leaving the button restores the original hover alpha")
end
SetItemRef("item:1")
assert(GameTooltip.visible,"tapping a chat link leaves other tooltips open")
GameTooltip.owner=ChatFrame1
GameTooltip:Show()
SetItemRef("questie:456")
assert(not GameTooltip.visible,"tapping a chat link closes an addon's hover tooltip for it")
do
    local cursorX, cursorY = 400, 300
    local savedCursor = GetCursorPosition
    GetCursorPosition = function() return cursorX, cursorY end
    local function tap(focus, unit)
        mouseFocus, mouseover = focus, unit
        active.scripts.OnEvent(active, "GLOBAL_MOUSE_UP", "LeftButton")
    end
    local function walkUnder(unit)
        mouseover = unit
        GameTooltip.owner = UIParent
        showUnitTooltip()
        return GameTooltip.visible
    end
    tap(WorldFrame, nil)
    clock = clock + 1
    assert(not walkUnder("Creature-1"), "a unit walking under a tapped spot on the ground shows no tooltip")
    -- WoW reports the tapped unit as the mouseover unit only after the button is released.
    tap(nil, nil)
    assert(walkUnder("Creature-2"), "the tapped unit shows its own tooltip")
    clock = clock + 1
    assert(walkUnder("Creature-2"), "the tapped unit keeps its own tooltip")
    assert(not walkUnder("Player-3"), "another unit walking under the tapped unit's spot shows no tooltip")
    cursorX = 420
    assert(walkUnder("Player-3"), "a pointer moved since the tap shows world tooltips again")
    cursorX = 400
    tap(ContainerFrame1 or CharacterFrame, nil)
    assert(walkUnder("Creature-1"), "a tap on a window leaves world tooltips alone")
    tap(WorldFrame, nil)
    GameTooltip.owner = PlayerFrame
    showUnitTooltip()
    assert(GameTooltip.visible, "unit frame tooltips stay open after a world tap")
    mouseFocus, mouseover = WorldFrame, nil
    GetCursorPosition = savedCursor
end
GameTooltip.owner=CharacterFrame
GameTooltip:Show()
GameTooltip_SetDefaultAnchor(GameTooltip)
do
    local targetLeft,targetBottom=topRect(TargetFrame)
    local tooltipLeft,_,_,tooltipHeight=topRect(GameTooltip)
    local tooltipTop=select(2,topRect(GameTooltip))+tooltipHeight
    assert(GameTooltip.anchor=="ANCHOR_NONE" and GameTooltip.point[1]=="TOPLEFT" and GameTooltip.point[2]==UIParent
        and math.abs(tooltipLeft-targetLeft)<.01 and tooltipTop<=targetBottom,
        "default world and experience tooltips open below the target frame, clear of the right side")
    -- Restricted auras can make positions secret in combat. Reading one errors in addon code.
    local secret=CreateFrame("Frame",nil,TargetFrame)
    secret:Show()
    secret.GetBottom=function() error("attempt to perform arithmetic on a secret value") end
    local getChildren=TargetFrame.GetChildren
    TargetFrame.GetChildren=function() return secret end
    GameTooltip_SetDefaultAnchor(GameTooltip)
    assert(GameTooltip.point[1]=="TOPLEFT" and GameTooltip.point[2]==UIParent,
        "a target child with a secret position keeps the tooltip below the target frame")
    local getLeft=TargetFrame.GetLeft
    TargetFrame.GetLeft=function() error("attempt to perform arithmetic on a secret value") end
    GameTooltip_SetDefaultAnchor(GameTooltip)
    assert(GameTooltip.point[2]==ChatFrame1 and GameTooltip.point[1]=="BOTTOMLEFT",
        "a secret target position falls back to chat instead of keeping Blizzard's extra corner point")
    TargetFrame.GetLeft,TargetFrame.GetChildren=getLeft,getChildren
    GameTooltip_SetDefaultAnchor(GameTooltip)
    -- Retail-based clients anchor the tooltip to its Edit Mode container and keep older points.
    local container=CreateFrame("Frame","GameTooltipDefaultContainer",UIParent)
    local moved=false
    function container:IsInDefaultPosition() return not moved end
    local points={}
    local saved={GameTooltip.SetPoint,GameTooltip.ClearAllPoints,GameTooltip.GetPoint,GameTooltip.GetNumPoints}
    function GameTooltip:SetPoint(...) points[#points+1]={...} self.point={...} end
    function GameTooltip:ClearAllPoints() points={} self.point=nil end
    function GameTooltip:GetPoint(index) return unpack(points[index or 1]) end
    function GameTooltip:GetNumPoints() return #points end
    -- Blizzard adds the container corner, then the touch hook runs.
    local function show()
        GameTooltip:SetPoint("TOPRIGHT",container,"TOPRIGHT",0,0)
        GameTooltip_SetDefaultAnchor(GameTooltip)
    end
    GameTooltip:ClearAllPoints()
    show()
    assert(#points==1 and points[1][1]=="TOPLEFT" and points[1][2]==UIParent,
        "the default Edit Mode tooltip position keeps the touch position below the target frame")
    moved=true
    show()
    assert(#points==1 and points[1][1]=="TOPRIGHT" and points[1][2]==container,
        "a tooltip moved in Edit Mode opens there, without the earlier touch point stretching it")
    menuChord("SHIFT-F8")
    show()
    ActionButton1:SetTooltip()
    for _,point in ipairs(points) do
        assert(point[2]~=ChatFrame1,"Inspect hotbar tooltips also open at the Edit Mode position")
    end
    assert(points[1][2]==container,"Inspect hotbar tooltips keep the Edit Mode corner")
    GameTooltip:ClearAllPoints()
    moved=false
    ActionButton1:SetTooltip()
    assert(#points==1 and points[1][2]==ChatFrame1,"without an Edit Mode position, Inspect tooltips cover chat")
    moved=true
    menuChord("SHIFT-F9")
    moved=false
    show()
    assert(#points==1 and points[1][2]==UIParent,"resetting the Edit Mode tooltip brings back the touch position")
    GameTooltip.SetPoint,GameTooltip.ClearAllPoints,GameTooltip.GetPoint,GameTooltip.GetNumPoints=unpack(saved)
    _G.GameTooltipDefaultContainer=nil
    GameTooltip_SetDefaultAnchor(GameTooltip)
end
assert(objects.WeHavePhonesTouchPointerRest.visible and objects.WeHavePhonesTouchPointerRest.mouse
    and objects.WeHavePhonesTouchPointerRest.point[1]=="TOPLEFT","a blank frame catches the pointer after camera drags")
do
    local home=objects.WeHavePhonesTouchPointerHome
    home.scripts.OnUpdate(home)
    assert(home.point[1]=="CENTER" and not home.mouse,"the middle of the screen takes touches outside camera drags")
    local clicks
    home.SetMouseClickEnabled=function(_,on) clicks=on end
    MouselookStart()
    home.scripts.OnUpdate(home)
    assert(clicks==false,"clicks pass through the blank frame to the world")
    assert(home.mouse,"a blank frame waits for the pointer in the middle during a camera drag")
    MouselookStop()
    clock=clock+.2
    home.scripts.OnUpdate(home)
    assert(home.mouse,"the blank frame catches the pointer when the drag ends")
    clock=clock+.2
    home.scripts.OnUpdate(home)
    assert(not home.mouse,"the middle takes touches again after the drag")
end
edit(ActionButton1)
assert(objects.WeHavePhonesTouchEditor.visible and actions[1][2]==101)
assert(objects.WeHavePhonesTouchChoice1.entry.name:find("Spell 1"))
assert(objects.WeHavePhonesTouchChoice1.label.text=="Spell 1\n|cffffffffRank 1|r","the rank has its own white line")
assert(objects.WeHavePhonesTouchChoice2.entry.name:find("Spell 3"),"passives excluded")
assert(objects.WeHavePhonesTouchChoice1.check.visible and objects.WeHavePhonesTouchChoice1.place.text=="Bar 1"
    and not objects.WeHavePhonesTouchChoice2.check.visible and objects.WeHavePhonesTouchChoice2.place.text=="",
    "the picker marks spells already on a bar and names the bar")
assert(not objects.WeHavePhonesTouchChoice3.visible,"future spells and hidden or inactive skill lines are excluded")
objects.WeHavePhonesTouchChoice2.scripts.OnClick(objects.WeHavePhonesTouchChoice2)
assert(actions[1][2]==103 and not cursor,"selection changes only the selected slot")
edit(ActionButton1)
clickText("Undo")
assert(actions[1][2]==101,"undo restores the original action")
pageClick("WeHavePhonesTouchPage1")
edit(ActionButton1)
clickText("Macros")
objects.WeHavePhonesTouchChoice1.scripts.OnClick(objects.WeHavePhonesTouchChoice1)
assert(actions[61][1]=="macro" and actions[61][2]==1)
edit(ActionButton1)
clickText("Items")
assert(not objects.WeHavePhonesTouchChoice1.check.visible,"an item that left the bars is not marked")
objects.WeHavePhonesTouchChoice1.scripts.OnClick(objects.WeHavePhonesTouchChoice1)
assert(actions[61][1]=="item" and actions[61][2]==500)
edit(ActionButton1)
clickText("Items")
assert(objects.WeHavePhonesTouchChoice1.place.text=="Bar 6","items on a later page of the main bar are marked too")
clickText("Cancel")
equipped={[13]=700,[14]=701}
edit(ActionButton1)
clickText("Items")
assert(objects.WeHavePhonesTouchChoice1.entry.name=="Test item\nTrinket 1","an equipped use trinket is listed first")
assert(objects.WeHavePhonesTouchChoice2.entry.key=="item:500","a trinket without a use effect is left out")
objects.WeHavePhonesTouchChoice1.scripts.OnClick(objects.WeHavePhonesTouchChoice1)
assert(actions[61][1]=="item" and actions[61][2]==700,"an equipped trinket can be placed on a bar")
edit(ActionButton1)
clickText("Undo")
assert(actions[61][2]==500,"undo restores the item the trinket replaced")
equipped={}
pageClick("WeHavePhonesTouchPage2")
edit(ActionButton1)
clickText("Clear slot")
assert(actions[1]==nil)
edit(ActionButton1)
clickText("Undo")
assert(actions[1][2]==101)
cursor={"item",900}
local before=notices
edit(ActionButton1)
assert(notices==before+1 and cursor[2]==900,"cursor contents never discarded to open editor")
cursor=nil
for chord,size in pairs({["CTRL-F9"]=.75,["CTRL-F10"]=.9,["SHIFT-F12"]=1.1,["SHIFT-F4"]=1.25,["SHIFT-F5"]=1.5,["SHIFT-F6"]=1.75}) do
    menuChord(chord)
    assert(UIParent:GetScale()==size and WeHavePhonesTouchDB.touchScale==size,"the touch menu sets the interface size to "..size)
end
menuChord("SHIFT-F6")
assert(UIParent:GetScale()==1.75 and WeHavePhonesTouchDB.touchScale==1.75,"the touch menu changes the interface size")
menuChord("SHIFT-F5")
local scale=UIParent:GetScale()
ChatFrameUtil.ActivateChat(ChatFrame1EditBox)
ChatFrameUtil.DeactivateChat(ChatFrame1EditBox)
assert(chatIcon()=="out" and ChatFrame1:GetHeight()==60,"chat the client opens while the world loads starts compact")
active.scripts.OnEvent(active,"PLAYER_ENTERING_WORLD")
assert(UIParent:GetScale()==scale,"re-entry never compounds scale")
ChatFrameUtil.ActivateChat(ChatFrame1EditBox)
assert(chatIcon()=="in","chat opened by the Enter that entered the world still types in expanded chat")
ChatFrameUtil.DeactivateChat(ChatFrame1EditBox)
assert(chatIcon()=="out" and ChatFrame1:GetHeight()==60,"chat opened by the Enter that entered the world starts compact")
boot(true)
assert(UIParent:GetScale()==scale,"reload never compounds scale")
boot(true,1.25)
assert(UIParent:GetScale()==1.25 and WeHavePhonesTouchDB.modeScale==1.25,"the app's interface size reaches each character at login")
menuChord("SHIFT-F6")
boot(true,1.25)
assert(UIParent:GetScale()==1.75,"an in-game size choice survives a reload until the app writes a new one")
boot(true,1.5)
assert(UIParent:GetScale()==scale,"a new app-wide size applies at the next launch")
-- Typing well after the world has loaded keeps chat expanded for reading.
active.scripts.OnEvent(active,"PLAYER_ENTERING_WORLD")
clock=clock+60
ChatFrameUtil.ActivateChat(ChatFrame1EditBox)
assert(ChatFrame1EditBox.point[1]=="TOP" and ChatFrame1EditBox.point[3]=="TOP"
    and -ChatFrame1EditBox.point[5]>=UIParent:GetHeight()*.14*controls() and -ChatFrame1EditBox.point[5]>=PlayerFrame:GetHeight()*PlayerFrame:GetScale(),
    "typing moves the chat box above the Android keyboard, below the unit frames and toolbar")
ChatFrameUtil.DeactivateChat(ChatFrame1EditBox)
assert(ChatFrame1EditBox.point[1]=="TOPLEFT" and ChatFrame1EditBox.point[2]==ChatFrame1 and ChatFrame1EditBox:GetWidth()==300,
    "the chat box returns to the chat frame after typing")
objects.WeHavePhonesTouchChatSize.scripts.OnClick(objects.WeHavePhonesTouchChatSize)
edit(ActionButton1)
combat=true
ChatFrame1:ApplySystemAnchor()
assert(ChatFrame1.point[3]=="CENTER","unprotected stock chat cannot move over the stick during combat")
ChatFrame1:SetSize(900,400)
assert(ChatFrame1:GetWidth()<400 and ChatFrame1:GetHeight()==60,"combat chat resizing preserves the compact layout")
ChatFrame1.protected=true
ChatFrame1:ApplySystemAnchor()
assert(ChatFrame1.point[3]=="BOTTOMLEFT","protected replacement chat frames remain untouched during combat")
ChatFrame1.protected=false
ChatFrame1:ApplySystemAnchor()
ActionButton1:SetTooltip()
assert(not GameTooltip.visible,"combat casting never opens hotbar tooltips")
menuChord("SHIFT-F8")
ActionButton1:SetTooltip()
assert(GameTooltip.visible and GameTooltip.point[2]==ChatFrame1,"Inspect can read action tooltips in combat")
menuChord("SHIFT-F9")
ActionButton1:SetTooltip()
assert(not GameTooltip.visible,"returning from combat Inspect suppresses later tooltip refreshes")
objects.WeHavePhonesTouchChatSize.scripts.OnClick(objects.WeHavePhonesTouchChatSize)
assert(ChatFrame1:GetHeight()>60,"unprotected stock chat can open its larger view during combat")
active.scripts.OnEvent(active,"PLAYER_REGEN_DISABLED")
assert(not objects.WeHavePhonesTouchEditor.visible,"combat closes the editor")
assert(ChatFrame1:GetHeight()==60 and chatIcon()=="out","combat returns chat to a few rows")
local debuffY=DebuffFrame.point[5]
buffs=12
active.scripts.OnEvent(active,"UNIT_AURA")
assert(DebuffFrame.point[5]<debuffY,"a second row of buffs moves debuffs down, in combat as well")
buffs=0
CharacterFrame:Show()
local oldScale=CharacterFrame:GetScale()
UpdateContainerFrameAnchors()
active.scripts.OnUpdate(active,.3)
assert(CharacterFrame:GetScale()==oldScale and CharacterFrame.point[3]=="TOPLEFT","window fitting never mutates secure frames in combat")
before=layout
pageClick("WeHavePhonesTouchPage2")
assert(actionPage==2 and ActionButton1.action==13 and layout==before,"secure paging works in combat without moving buttons")
active.scripts.OnEvent(active,"UI_SCALE_CHANGED")
assert(layout==before,"secure buttons untouched in combat")
active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
assert(layout==before,"display changes defer secure layout until combat ends")
objects.WeHavePhonesTouchChoice1.scripts.OnClick(objects.WeHavePhonesTouchChoice1)
assert(actions[1][2]==101,"stale picker callbacks cannot edit in combat")
boot(false)
assert(values.useUiScale=="1","restoration waits until out of combat")
combat=false
active.scripts.OnEvent(active,"PLAYER_REGEN_ENABLED")
for k,v in pairs(original) do assert(values[k]==v,"restore CVar "..k) end
assert(UIParent:GetScale()==1 and not extraBars[1] and not extraBars[2] and extraBars[3],"root scale and extra bars restored without changing another bar")
assert(CastingBarFrame.point[5]==60,"opting out restores the stock cast bar position")
assert(ChatFrame1.width==300 and ChatFrame1.height==150,"chat geometry restored")
assert(StanceBar:GetScale()==1 and PetActionBar:GetScale()==1 and StatusTrackingBarManager:GetScale()==1
    and SwingTimerMainHandFrame:GetScale()==1,"class, experience and swing timer scaling restore on opt-out")
assert(MicroMenuContainer.visible and BagsBar.visible and MicroButtonAndBagsBar.visible,"stock shortcuts restore on opt-out")
assert(QuestWatchFrame.visible and QuestWatchFrame:GetScale()==1 and QuestWatchFrame.point[3]=="TOPRIGHT",
    "opting out restores stock tracker geometry and visibility")
assert(Questie_BaseFrame:GetScale()==.85 and Questie_BaseFrame.point[3]=="TOPLEFT"
    and Questie_BaseFrame.point[4]==120 and Questie_BaseFrame.point[5]==-240,
    "opting out leaves addon tracker geometry untouched")
assert(QuestWatchFrame:GetParent()==UIParent,"opting out restores MoP's stock tracker parent")
assert(MultiBarBottomLeft:GetParent()==UIParent and MultiBarBottomRight:GetParent()==UIParent,"opting out returns the extra grids to their parent")
assert(PartyFrame.MemberFrame1.point[2]==PartyFrame and PartyFrame.MemberFrame1.point[3]=="TOPLEFT"
    and PartyFrame.MemberFrame1:GetScale()==1 and PartyFrame.Background:GetAlpha()==.6,
    "pooled party frames and their original backdrop restore on opt-out")
assert(next(held)==nil and next(WeHavePhonesTouchAccount.cvars)==nil and WeHavePhonesTouchDB.cvars==nil)
ActionButton1:SetTooltip()
assert(GameTooltip.visible,"opting out restores normal hotbar tooltips")
WOW_PROJECT_ID=3
boot(true)
active.scripts.OnEvent(active,"QUEST_LOG_UPDATE")
assert(MicroMenuContainer.visible and BagsBar.visible and StanceBar:GetScale()==1,
    "other WoW editions retain their stock HUD even after quest events")
boot(false)
-- Retail has no legacy spellbook globals, a reagent bag and pooled stock
-- containers. Exercise the real branch with those old entry points absent.
WOW_PROJECT_ID=WOW_PROJECT_MAINLINE
WeHavePhonesTouchDB,WeHavePhonesTouchAccount=nil,nil
PlayerCastingBarFrame=CreateFrame("StatusBar","PlayerCastingBarFrame",UIParent)
PlayerCastingBarFrame:SetSize(220,20)
function PlayerCastingBarFrame:IsInitialized() return true end
function PlayerCastingBarFrame:IsInDefaultPosition() return not self.moved end
function PlayerCastingBarFrame:OnSystemPositionChange() self.moved=true end
function PlayerCastingBarFrame:BreakFromFrameManager() self.ignoreFramePositionManager=true end
function PlayerCastingBarFrame:ApplySystemAnchor()
    self.ignoreFramePositionManager=nil
    methods.ClearAllPoints(self)
    methods.SetPoint(self,"BOTTOM",UIParent,"BOTTOM",0,60)
end
PlayerCastingBarFrame:ApplySystemAnchor()
GetNumSpellTabs,GetSpellTabInfo,GetSpellBookItemInfo,IsPassiveSpell=nil,nil,nil,nil
GetSpellBookItemName,GetSpellBookItemTexture,PickupSpellBookItem=nil,nil,nil
GetItemInfo,PickupItem,PickupSpell,UnitBuff=nil,nil,nil,nil
Constants={InventoryConstants={NumBagSlots=4,NumReagentBagSlots=1}}
Enum.SpellBookSpellBank,Enum.SpellBookItemType={Player=0},{Spell=1,FutureSpell=2,Flyout=4}
local retailPickup
C_SpellBook={
    GetNumSpellBookSkillLines=function() return 3 end,
    GetSpellBookSkillLineInfo=function(tab)
        return {itemIndexOffset=(tab-1)*5,numSpellBookItems=5,shouldHide=tab==2,offSpecID=tab==3 and 71 or nil}
    end,
    GetSpellBookItemInfo=function(slot,bank)
        assert(bank==0 and slot<=5,"hidden and inactive skill lines are not enumerated")
        return {itemType=slot==3 and 2 or slot==5 and 4 or 1,name="Retail spell "..slot,subName=slot==1 and "Rank 2" or "",
            iconID=slot,spellID=200+slot,
            isPassive=slot==2,isOffSpec=slot==4}
    end,
    PickupSpellBookItem=function(slot,bank) assert(bank==0) retailPickup=slot cursor={"spell",200+slot} end,
}
C_Item={GetItemInfo=function() return "Retail reagent" end,PickupItem=function(id) cursor={"item",id} end}
C_Spell={PickupSpell=function(id) cursor={"spell",id} end}
local restrictedAuras, secretAuraIndex, deniedAuraAccess, auraQueries = false, false, false, 0
C_Secrets={ShouldAurasBeSecret=function() return restrictedAuras end,
    ShouldUnitAuraIndexBeSecret=function() return secretAuraIndex end}
C_UnitAuras={GetBuffDataByIndex=function(_,i)
    auraQueries=auraQueries+1
    assert(not restrictedAuras and not secretAuraIndex,"Retail aura data is restricted to the stock UI")
    if deniedAuraAccess then error("Aura access became unavailable") end
    if i<=buffs then return {} end
end}
MainActionBar=CreateFrame("Frame","MainActionBar",UIParent)
for _,name in ipairs({"ActionBarPageNumber","EndCaps","BorderArt"}) do
    MainActionBar[name]=CreateFrame("Frame",nil,MainActionBar)
    MainActionBar[name]:Show()
end
MicroMenu=CreateFrame("Frame","MicroMenu",UIParent)
MicroMenu:Show()
ObjectiveTrackerFrame=CreateFrame("Frame","ObjectiveTrackerFrame",UIParent)
ObjectiveTrackerFrame:SetSize(280,400)
ObjectiveTrackerFrame:SetPoint("TOPRIGHT",UIParent,"TOPRIGHT",-20,-200)
ObjectiveTrackerFrame:Show()
-- Retail Edit Mode overrides geometry methods with global layout callbacks.
-- Those callbacks can query restricted auras when an addon resizes a tracker.
local stockTrackerLayout
ObjectiveTrackerFrame.SetScaleBase=methods.SetScale
-- Retail's container lists only what fits its own height. In its default place
-- UpdateHeight sets that height from its parent and offset, 20 pixels here.
ObjectiveTrackerFrame.anchors={}
function ObjectiveTrackerFrame:SetPointBase(...)
    table.insert(self.anchors,{...})
    return methods.SetPoint(self,...)
end
function ObjectiveTrackerFrame:ClearAllPointsBase()
    self.anchors={}
    return methods.ClearAllPoints(self)
end
function ObjectiveTrackerFrame:UpdateHeight() self:SetHeight(20) end
-- Edit Mode's managed frame methods: leaving the right-hand container, and returning to it.
function ObjectiveTrackerFrame:BreakFromFrameManager()
    assert(not combat,"the tracker leaves Blizzard's container only out of combat")
    self.ignoreFramePositionManager=true
end
function ObjectiveTrackerFrame:ApplySystemAnchor()
    self.ignoreFramePositionManager=self.moved and true or nil
    self:ClearAllPointsBase()
    self:SetPointBase(unpack(self.moved or {"TOPRIGHT",UIParent,"TOPRIGHT",-20,-200}))
end
function ObjectiveTrackerFrame:IsInitialized() return true end
function ObjectiveTrackerFrame:IsInDefaultPosition() return not self.moved end
for _,method in ipairs({"SetScale","SetPoint","ClearAllPoints"}) do
    local base=ObjectiveTrackerFrame[method.."Base"]
    ObjectiveTrackerFrame[method]=function(self,...)
        assert(stockTrackerLayout or not (combat or restrictedAuras),"Retail Edit Mode layout queried restricted auras")
        return base(self,...)
    end
end
local function stockTrackerAnchor(...)
    stockTrackerLayout=true
    ObjectiveTrackerFrame:SetPoint(...)
    stockTrackerLayout=false
end
QuestWatchFrame=nil
Questie_BaseFrame=nil
ContainerFrame1.bags=nil
KEYRING_CONTAINER=nil
ContainerFrameCombinedBags=CreateFrame("Frame","ContainerFrameCombinedBags",UIParent)
ContainerFrameCombinedBags:SetSize(550,500)
local retailContainers={ContainerFrameCombinedBags,ContainerFrame1,ContainerFrame2}
ContainerFrameUtil_EnumerateContainerFrames=function() return ipairs(retailContainers) end
CloseAllBags=function() for _,object in ipairs(retailContainers) do object:Hide() end end
CloseAllBags()
OpenBag=function(id)
    assert(id==5,"reagent bag uses its actual Retail ID")
    ContainerFrame2.id=id
    ContainerFrame2:Show()
    UpdateContainerFrameAnchors()
end
OpenAllBags=function() ContainerFrameCombinedBags:Show() UpdateContainerFrameAnchors() end
C_Container.GetContainerNumSlots=function(bag) return (bag==0 or bag==5) and 1 or 0 end
C_Container.GetContainerItemInfo=function(bag) if bag==5 then return {itemID=501,iconFileID=56} end end
C_Container.PickupContainerItem=function(bag,slot) assert(bag==5 and slot==1) cursor={"item",501} end
for i=1,12 do _G["ActionButton"..i]:SetSize(45,45) end
for name,size in pairs({PlayerSpellsFrame={1200,650},LegacySystemFrame={1150,720},ProfessionsBookFrame={550,550},ProfessionsFrame={1000,650}}) do
    local object=CreateFrame("Frame",name,UIParent)
    object:SetSize(unpack(size))
    object:SetPoint("TOPLEFT",UIParent,"TOPLEFT",10,-10)
    panelSizes[name]=size
end
actionPage=1
C_ActionBar.SetActionBarPage(1)
UIParent:SetSize(1600,900)
-- Retail's loot window: ShowUIPanel, then its Edit Mode anchor, on every open.
function LootFrame:Open()
    self:Show()
    self:ClearAllPoints()
    self:SetPoint(unpack(self.moved or {"TOPLEFT",UIParent,"TOPLEFT",10,-10}))
end
function LootFrame:IsInitialized() return true end
function LootFrame:IsInDefaultPosition() return not self.moved end
boot(true)
assert(not MicroMenu.visible and not MainActionBar.EndCaps.visible and not MainActionBar.BorderArt.visible,
    "Retail desktop shortcuts and art leave the touch workspace free")
assert(ObjectiveTrackerFrame.point[3]=="CENTER" and PlayerFrame.point[3]=="TOPLEFT",
    "Retail's tracker and Edit Mode unit frames fit the touch layout")
close(ActionButton1:GetScale()*45,36*1.35,"Retail actions have the same physical size as Classic actions")
assert(ActionButton1.scripts.OnMouseUp,"Retail hotbars can be edited by holding")
assert(held["CTRL-SHIFT-F6"]=="TOGGLEPROFESSIONBOOK","Retail opens its profession book instead of the removed Skills binding")
assert(held["CTRL-SHIFT-UP"]==nil,"Retail has no Legacies to open")
if GEOMETRY_PATH then geometry=assert(io.open(GEOMETRY_PATH,"a")) end
for _,scale in ipairs(TOUCH_SCALES) do
    WeHavePhonesTouchDB.touchScale=scale
    for _,aspect in ipairs({1,6/5,5/4,4/3,3/2,16/10,16/9,2,19.5/9,21/9,32/9}) do
        local height=768/scale
        local width=height*aspect
        UIParent:SetSize(width,height)
        active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
        for i=1,12 do exportGeometry(_G["ActionButton"..i],width,height,"action") end
        checkChatLayout(width,height,aspect)
        for _,info in ipairs({{"WeHavePhonesTouchPager","pager"},{"MinimapCluster","minimap"},{"PlayerFrame","unit"},
            {"TargetFrame","unit"},{"BuffFrame","aura"},{"DebuffFrame","aura"}}) do exportGeometry(_G[info[1]],width,height,info[2]) end
        local left,_,w=topRect(TargetFrame)
        local zone=aspect<1.59 and select(1,topRect(MinimapCluster)) or width-(.312+math.max(.42,math.min(.75,aspect-1.1)))*height
        assert(left+w<=zone,"Retail unit frames cannot reach the toolbar or minimap")
        for _,name in ipairs({"PlayerSpellsFrame","LegacySystemFrame","ProfessionsBookFrame","ProfessionsFrame","WorldMapFrame"}) do
            checkWorkspace({name},0)
            workspaceScenarios=workspaceScenarios+1
        end
    end
end
if geometry then geometry:close() end
closeWorkspace()
LootFrame:Open()
UpdateContainerFrameAnchors()
assert(LootFrame.point[1]=="CENTER" and LootFrame.point[3]=="CENTER" and LootFrame:GetScale()==1,
    "Retail's loot window opens in the middle of the screen")
checkWorkspace({"CharacterFrame"},0)
closeWorkspace()
combat=true
LootFrame:Open()
assert(LootFrame.point[1]=="CENTER","the loot window opens in the same place in combat")
combat=false
LootFrame:Hide()
LootFrame.moved={"TOPLEFT",UIParent,"TOPLEFT",300,-40}
LootFrame:Open()
assert(LootFrame.point[1]=="TOPLEFT" and LootFrame.point[4]==300,"a loot window moved in Edit Mode keeps its place")
LootFrame.moved=nil
LootFrame:Hide()
ContainerFrame1.bags=nil
UIParent:SetSize(1600,900)
WeHavePhonesTouchDB.touchScale=1.5
active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
edit(ActionButton1)
assert(objects.WeHavePhonesTouchChoice1.entry.name=="Retail spell 1" and objects.WeHavePhonesTouchChoice2.entry==nil,
    "Retail spell picker excludes passive, future, flyout and off-spec entries")
assert(objects.WeHavePhonesTouchChoice1.label.text=="Retail spell 1\n|cffffffffRank 2|r",
    "Forever's Classic spell ranks show on the Retail spellbook path")
objects.WeHavePhonesTouchChoice1.scripts.OnClick(objects.WeHavePhonesTouchChoice1)
assert(retailPickup==1 and actions[1][2]==201 and not cursor,"Retail spells retain their book slot and bank")
edit(ActionButton1)
assert(objects.WeHavePhonesTouchChoice1.place.text=="Bar 1","Retail spells on a bar are marked by spell ID")
clickText("Undo")
assert(actions[1][2]==101,"Retail spell Undo uses C_Spell without deprecated globals")
edit(ActionButton1)
clickText("Items")
assert(objects.WeHavePhonesTouchChoice1.entry.name=="Retail reagent","Retail item choices include the reagent bag")
objects.WeHavePhonesTouchChoice1.scripts.OnClick(objects.WeHavePhonesTouchChoice1)
assert(actions[1][2]==501)
edit(ActionButton1)
clickText("Clear slot")
edit(ActionButton1)
clickText("Undo")
assert(actions[1][2]==501,"Retail item Undo uses C_Item")
clickText("Cancel")
ContainerFrameCombinedBags:Show()
UpdateContainerFrameAnchors()
assert(ContainerFrameCombinedBags.point[3]=="CENTER" and not objects.WeHavePhonesTouchInventory.visible,
    "Retail combined inventory is fitted without pretending it is a single bag page")
CloseAllBags()
ContainerFrame1.id=0
ContainerFrame1:Show()
UpdateContainerFrameAnchors()
assert(objects.WeHavePhonesTouchBag5 and objects.WeHavePhonesTouchInventory.visible,
    "Retail separate bags include the reagent page")
cursor={"item",900}
objects.WeHavePhonesTouchBag5.scripts.OnClick()
assert(ContainerFrame2.visible and not ContainerFrame1.visible and cursor[2]==900,
    "Retail bag paging preserves a carried item")
assert(objects.WeHavePhonesTouchBag5.active,"Retail reagent page is highlighted")
cursor=nil
CloseAllBags()
local immediateAfter, pending = C_Timer.After, {}
C_Timer.After=function(_,fn) pending[#pending+1]=fn end
local function flushLayout()
    local callbacks=pending
    pending={}
    for _,fn in ipairs(callbacks) do fn() end
    -- One-shot queue frames run on the next frame's OnUpdate.
    for _,object in ipairs(all) do
        if object~=active and object.visible and object.scripts.OnUpdate then object.scripts.OnUpdate(object,0) end
    end
end
BuffFrame:SetSize(385,135)
buffs=12
active.scripts.OnEvent(active,"UNIT_AURA")
flushLayout()
local _,_,_,_,debuffY=DebuffFrame:GetPoint(1)
close(debuffY,-(900*.14+4+90),"Retail spacing counts accessible buffs rather than the stock frame's empty rows")
local publicQueries=auraQueries
restrictedAuras=true
active.scripts.OnEvent(active,"UNIT_AURA")
flushLayout()
assert(auraQueries==publicQueries,"aura restrictions are respected before combat lockdown begins")
restrictedAuras=false
secretAuraIndex=true
active.scripts.OnEvent(active,"UNIT_AURA")
flushLayout()
assert(auraQueries==publicQueries,"individually secret auras are never queried")
secretAuraIndex=false
deniedAuraAccess=true
active.scripts.OnEvent(active,"UNIT_AURA")
flushLayout()
local _,_,_,_,deniedDebuffY=DebuffFrame:GetPoint(1)
close(deniedDebuffY,debuffY,"a denied aura query retains the last accessible spacing")
deniedAuraAccess=false
-- Buffs moved in Edit Mode stay there. Debuffs keep the touch position until they move too.
local touchBuff,buffDefault={unpack(BuffFrame.point)},false
function BuffFrame:IsInDefaultPosition() return buffDefault end
BuffFrame:SetPoint("CENTER",UIParent,"CENTER",120,40)
active.scripts.OnEvent(active,"UNIT_AURA")
flushLayout()
assert(BuffFrame.point[1]=="CENTER" and BuffFrame.point[4]==120,"buffs moved in Edit Mode keep that position")
assert(DebuffFrame.point[1]=="TOPRIGHT","debuffs keep the touch position when only buffs moved")
assert(not (WeHavePhonesTouchDB.hud or {}).BuffFrame,"turning touch off leaves moved buffs where the player put them")
buffDefault=true
BuffFrame:SetPoint("TOPRIGHT",UIParent,"TOPRIGHT",-205,-13)
flushLayout()
assert(BuffFrame.point[1]=="TOPRIGHT" and BuffFrame.point[4]==touchBuff[4] and BuffFrame.point[5]==touchBuff[5],
    "buffs reset in Edit Mode return to the touch position")
BuffFrame.IsInDefaultPosition=nil
-- A minimap moved or resized in Edit Mode stays as the player set it.
Enum.EditModeMinimapSetting={Size=2}
local touchMap,mapDefault,mapSize={MinimapCluster.point,MinimapCluster:GetScale()},true,100
function MinimapCluster:IsInDefaultPosition() return mapDefault end
function MinimapCluster:GetSettingValue() return mapSize end
mapSize=150
MinimapCluster:SetScale(1.5)
flushLayout()
assert(MinimapCluster:GetScale()==1.5,"a minimap resized in Edit Mode keeps its size")
assert(not (WeHavePhonesTouchDB.hud or {}).MinimapCluster,"turning touch off leaves an edited minimap as the player set it")
mapSize,mapDefault=100,false
MinimapCluster:SetPoint("CENTER",UIParent,"CENTER",0,0)
flushLayout()
assert(MinimapCluster.point[1]=="CENTER","a minimap moved in Edit Mode keeps its position")
mapDefault=true
MinimapCluster:SetPoint("TOPRIGHT",UIParent,"TOPRIGHT",0,0)
flushLayout()
assert(MinimapCluster:GetScale()==touchMap[2] and MinimapCluster.point[4]==touchMap[1][4],
    "a minimap reset in Edit Mode returns to the touch layout")
MinimapCluster.IsInDefaultPosition,MinimapCluster.GetSettingValue=nil,nil
restrictedAuras=true
combat=true
local beforeRetail=layout
assert(ObjectiveTrackerFrame.ignoreFramePositionManager,
    "Retail's tracker leaves Blizzard's right-hand container, which moved it back right in combat")
-- Should anything else move it in combat, it still waits for combat to end.
stockTrackerAnchor("TOPRIGHT",UIParent,"TOPRIGHT",0,-300)
assert(ObjectiveTrackerFrame.point[3]=="TOPRIGHT","Retail tracker hooks let Blizzard finish its layout first")
flushLayout()
assert(ObjectiveTrackerFrame.point[3]=="TOPRIGHT","Retail's tracker is never moved in combat, which would taint Blizzard's updates")
combat=false
active.scripts.OnEvent(active,"PLAYER_REGEN_ENABLED")
flushLayout()
assert(ObjectiveTrackerFrame.point[3]=="CENTER","Retail's tracker returns to the touch layout after combat")
combat=true
beforeRetail=layout
-- Restricted aura information may arrive before InCombatLockdown becomes true.
active.scripts.OnEvent(active,"UNIT_AURA")
flushLayout()
assert(layout==beforeRetail,"secret aura updates never relayout protected hotbars")
C_Timer.After=immediateAfter
pageClick("WeHavePhonesTouchPage2")
active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
assert(actionPage==2 and layout==beforeRetail,"Retail paging stays secure and geometry waits for combat to end")
active.scripts.OnEvent(active,"PLAYER_REGEN_DISABLED")
edit(ActionButton1)
assert(not objects.WeHavePhonesTouchEditor.visible,"Retail editor cannot open in combat")
combat=false
restrictedAuras=false
active.scripts.OnEvent(active,"PLAYER_REGEN_ENABLED")
boot(false)
assert(MicroMenu.visible and MainActionBar.EndCaps.visible and MainActionBar.BorderArt.visible,
    "Retail stock shortcuts and art restore on opt-out")
assert(PlayerCastingBarFrame.point[5]==60 and not PlayerCastingBarFrame.ignoreFramePositionManager,
    "opting out returns the cast bar to Blizzard's bottom frame manager")
assert(ObjectiveTrackerFrame.point[3]=="TOPRIGHT" and ObjectiveTrackerFrame:GetScale()==1
    and not ObjectiveTrackerFrame.ignoreFramePositionManager,
    "Retail tracker returns to Blizzard's container on opt-out")
-- Forever reports its own project with the Retail UI and none of the Classic globals.
WOW_PROJECT_CAMELOT=18
WOW_PROJECT_ID=WOW_PROJECT_CAMELOT
-- Edit Mode systems wrap their geometry methods in Lua that tracks snapped bars.
-- Running those wrappers from the addon taints MainActionBar's combat layout.
local editModeCalls=0
for _,object in ipairs({PlayerFrame,TargetFrame,MinimapCluster,BuffFrame,DebuffFrame,StanceBar,PetActionBar,ChatFrame1,PlayerCastingBarFrame,
    MicroMenu,MultiBarBottomLeft,MultiBarBottomRight}) do
    for _,method in ipairs({"SetPoint","ClearAllPoints","SetScale","Hide","SetShown"}) do
        object[method.."Base"]=methods[method]
        object[method]=function(self,...) editModeCalls=editModeCalls+1 return methods[method](self,...) end
    end
end
boot(true)
active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
assert(editModeCalls==0,"Forever's Edit Mode frames move through their Base methods")
assert(PlayerCastingBarFrame.ignoreFramePositionManager,"Forever's casting bar keeps its anchor when a cast starts")
local _,castBottom=topRect(PlayerCastingBarFrame)
assert(castBottom>60 and castBottom<=UIParent:GetHeight()*.30,"Forever raises the player's casting bar")
assert(not MicroMenu.visible and not MainActionBar.EndCaps.visible,"Forever gets the Retail touch layout")
assert(ObjectiveTrackerFrame.point[3]=="CENTER" and PlayerFrame.point[3]=="TOPLEFT",
    "Forever's tracker and Edit Mode unit frames fit the touch layout")
-- Forever's quests showed nowhere: the stock tracker hid itself with a 20-pixel height.
do
    local anchors=ObjectiveTrackerFrame.anchors
    assert(#anchors==2 and anchors[1][1]=="TOPLEFT" and anchors[2][1]=="BOTTOMLEFT",
        "Forever's tracker is anchored top and bottom, so its height outlasts UpdateHeight")
    local span=(anchors[1][5]-anchors[2][5])*ObjectiveTrackerFrame:GetScale()
    assert(span>=100 and span<UIParent:GetHeight()*.65,"Forever's tracker gets room for its quests: "..span)
    close(ObjectiveTrackerFrame:GetHeight()*ObjectiveTrackerFrame:GetScale(),span,
        "Forever's tracker keeps its size when Blizzard re-anchors it by the top alone")
    -- The managed right-hand container moves it after every tracker update.
    ObjectiveTrackerFrame:ClearAllPointsBase()
    ObjectiveTrackerFrame:SetPointBase("TOPRIGHT",UIParent,"TOPRIGHT",0,-31)
    flushLayout()
    anchors=ObjectiveTrackerFrame.anchors
    assert(#anchors==2 and anchors[1][3]=="CENTER","Forever's tracker returns from Blizzard's managed container")
    -- Forever's tracker update drops timers created from its Show. The refit must not wait on one.
    local after=C_Timer.After
    C_Timer.After=function() end
    ObjectiveTrackerFrame:Show()
    C_Timer.After=after
    ObjectiveTrackerFrame:ClearAllPointsBase()
    ObjectiveTrackerFrame:SetPointBase("TOPRIGHT",UIParent,"TOPRIGHT",0,-31)
    flushLayout()
    anchors=ObjectiveTrackerFrame.anchors
    assert(#anchors==2 and anchors[1][3]=="CENTER","a dropped timer never leaves Forever's tracker in the managed container")
    -- A new target frame: the managed container re-anchors the tracker, sizes it to
    -- 20 pixels, and Blizzard's update hides it before the refit restores its room.
    local updates=0
    ObjectiveTrackerFrame.MarkDirty=function() updates=updates+1 end
    local function starve()
        ObjectiveTrackerFrame:ClearAllPointsBase()
        ObjectiveTrackerFrame:SetPointBase("TOPRIGHT",UIParent,"TOPRIGHT",0,-31)
        ObjectiveTrackerFrame:UpdateHeight()
        ObjectiveTrackerFrame:Hide()
        flushLayout()
    end
    starve()
    assert(updates==1,"a tracker hidden for lack of room asks Blizzard for one update once it has room")
    ObjectiveTrackerFrame:Show()
    flushLayout()
    assert(updates==1,"a shown tracker with room needs no extra update")
    combat=true
    starve()
    assert(updates==1,"the tracker update that rebuilds quest item buttons waits for combat to end")
    combat=false
    active.scripts.OnEvent(active,"PLAYER_REGEN_ENABLED")
    flushLayout()
    assert(updates==2,"the deferred tracker update runs after combat")
    ObjectiveTrackerFrame.MarkDirty=nil
    ObjectiveTrackerFrame:Show()
    -- Edit Mode: the player can put the tracker anywhere, and it stays there.
    local tracker=ObjectiveTrackerFrame
    tracker.isDragging=true
    tracker:ClearAllPointsBase()
    tracker:SetPointBase("TOPLEFT",UIParent,"TOPLEFT",900,-400)
    flushLayout()
    assert(tracker.point[3]=="TOPLEFT" and tracker.point[4]==900,"an Edit Mode drag is not pulled back to the touch place")
    tracker.isDragging=nil
    tracker.moved={"TOP",UIParent,"TOP",300,-120}
    tracker:ApplySystemAnchor()
    flushLayout()
    assert(tracker.point[1]=="TOP" and tracker.point[4]==300 and tracker:GetScale()==1,
        "a tracker moved in Edit Mode keeps its place at its own scale")
    combat=true
    active.scripts.OnEvent(active,"PLAYER_REGEN_DISABLED")
    flushLayout()
    combat=false
    active.scripts.OnEvent(active,"PLAYER_REGEN_ENABLED")
    active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
    flushLayout()
    assert(tracker.point[1]=="TOP" and tracker.point[4]==300,"a moved tracker keeps its place through combat and relayouts")
    -- Resetting it in Edit Mode returns it to the touch layout.
    tracker.moved=nil
    tracker:ApplySystemAnchor()
    flushLayout()
    assert(tracker.point[3]=="CENTER" and tracker.ignoreFramePositionManager,"a reset tracker returns to the touch place")
    -- With touch turned off, Edit Mode places a moved tracker again.
    tracker.moved={"TOP",UIParent,"TOP",300,-120}
    tracker:ApplySystemAnchor()
    flushLayout()
    boot(false)
    assert(tracker.point[1]=="TOP" and tracker.point[4]==300 and tracker:GetScale()==1,
        "a moved tracker keeps its Edit Mode place after touch is turned off")
    tracker.moved=nil
    tracker:ApplySystemAnchor()
    boot(true)
    flushLayout()
    assert(tracker.point[3]=="CENTER","the default tracker returns to the touch place")
end
-- Dragging, dropping and resetting the stock HUD frames.
do
    local function editModeFrame(object)
        object.IsInitialized=function() return true end
        object.IsInDefaultPosition=function(self) return not self.moved end
        object.SetPointBase=object.SetPointBase or methods.SetPoint
        object.SetScaleBase=object.SetScaleBase or methods.SetScale
        object.OnSystemPositionChange=function(self) self.moved=true end
        object.ApplySystemAnchor=function(self) self:SetPointBase("TOP",UIParent,"TOP",0,0) end
    end
    local function relayout()
        active.scripts.OnEvent(active,"DISPLAY_SIZE_CHANGED")
        flushLayout()
    end
    for _,name in ipairs({"PlayerFrame","TargetFrame","StanceBar","PetActionBar","PossessActionBar",
        "SwingTimerMainHandFrame","PlayerCastingBarFrame"}) do
        local object=_G[name]
        editModeFrame(object)
        relayout()
        local touchPoint,touchScale=object.point[4],object:GetScale()
        object.isDragging=true
        object:SetPointBase("CENTER",UIParent,"CENTER",123/touchScale,45/touchScale)
        relayout()
        assert(object.point[1]=="CENTER" and object:GetScale()==touchScale, name.." remains under the pointer")
        object.isDragging=false
        object:OnSystemPositionChange()
        flushLayout()
        assert(object.point[1]=="CENTER" and math.abs(object.point[4]-123)<.001 and object:GetScale()==1,
            name.." moved in Edit Mode keeps its place at its own scale")
        if name=="PetActionBar" then
            assert(PossessActionBar.point[1]=="BOTTOMLEFT" and PossessActionBar.point[4]~=123,
                "moving the pet bar leaves the possession bar in the touch footer")
        end
        object.moved=nil
        object:ApplySystemAnchor()
        flushLayout()
        -- Swing timers are only scaled where Blizzard stacks them.
        assert((object.point[4]==touchPoint or name=="SwingTimerMainHandFrame") and object:GetScale()==touchScale,
            name.." returns to the touch layout after an Edit Mode reset")
    end
    editModeFrame(PartyFrame)
    for i=1,4 do PartyFrame["MemberFrame"..i]:Show() end
    relayout()
    assert(PartyFrame.MemberFrame1.point[3]=="CENTER","party members start in the touch row")
    PartyFrame:OnSystemPositionChange()
    flushLayout()
    assert(PartyFrame.MemberFrame1.point[2]==PartyFrame and PartyFrame.MemberFrame1:GetScale()==1
        and PartyFrame.Background:GetAlpha()==.6,"party frames moved in Edit Mode keep Blizzard's own layout")
    PartyFrame.moved=nil
    PartyFrame:ApplySystemAnchor()
    flushLayout()
    assert(PartyFrame.MemberFrame1.point[3]=="CENTER","reset party frames return to the touch row")
    for i=1,4 do PartyFrame["MemberFrame"..i]:Hide() end
    -- With touch turned off, a moved frame keeps its Edit Mode place.
    PlayerFrame.moved=true
    PlayerFrame:ClearAllPointsBase()
    PlayerFrame:SetPointBase("CENTER",UIParent,"CENTER",123,45)
    relayout()
    boot(false)
    assert(PlayerFrame.point[1]=="CENTER" and PlayerFrame.point[4]==123,"a moved player frame keeps its place after touch is turned off")
    PlayerFrame.moved=nil
    boot(true)
    relayout()
    assert(PlayerFrame.point[3]=="TOPLEFT","the default player frame returns to the touch place")

    local manager=StatusTrackingBarManager
    local main=CreateFrame("Frame","MainStatusTrackingBarContainer",manager)
    local secondary=CreateFrame("Frame","SecondaryStatusTrackingBarContainer",manager)
    for _,object in ipairs({main,secondary}) do editModeFrame(object) end
    relayout()
    local touchScale=manager:GetScale()
    for _,object in ipairs({main,secondary}) do
        object:SetPointBase("TOP",UIParent,"TOP",50,-100)
        object:OnSystemPositionChange()
        flushLayout()
        assert(manager:GetScale()==1 and object.point[4]==50,
            "each moved status bar uses the stock manager scale")
        object.moved=nil
        object:ApplySystemAnchor()
        flushLayout()
        assert(manager:GetScale()==touchScale,"resetting a status bar restores the touch fit")
    end

    local totems=CreateFrame("Frame","MultiCastActionBarFrame",UIParent)
    function totems:SetClampRectInsets(left, right) self.clamp={left,right} end
    editModeFrame(totems)
    totems:SetPointBase("BOTTOMLEFT",UIParent,"BOTTOMLEFT",0,0)
    totems:Show()
    boot(true, nil, true)
    flushLayout()
    local touchX,touchScale=totems.point[4],totems:GetScale()
    assert(totems.point[1]=="LEFT" and totems.point[3]=="BOTTOMLEFT","totems start beside the touch wheel")
    totems:SetPointBase("CENTER",UIParent,"CENTER",100/touchScale,20/touchScale)
    totems:OnSystemPositionChange()
    flushLayout()
    assert(totems:GetScale()==1 and math.abs(totems.point[4]-100)<.001
        and totems.clamp[1]==0 and totems.clamp[2]==0,"moving totems restores their stock scale and clamping")
    totems.moved=nil
    totems:ApplySystemAnchor()
    flushLayout()
    assert(totems.point[4]==touchX and totems:GetScale()==touchScale,"resetting totems puts them beside the wheel")
    totems:Hide()
    boot(true)
end
assert(held["CTRL-SHIFT-F6"]=="TOGGLEPROFESSIONBOOK","Forever opens its profession book")
assert(held["CTRL-SHIFT-UP"]=="TOGGLELEGACYSYSTEM","Forever opens its Legacies")
do
    -- The app sends where the toolbar ends for each interface size, in game heights.
    local function scoreTop()
        local widget=UIWidgetTopCenterContainerFrame
        return -widget.point[5]*widget:GetEffectiveScale()/UIParent:GetEffectiveScale()/UIParent:GetHeight()
    end
    boot(true)
    flushLayout()
    local percent=math.floor((WeHavePhonesTouchDB.touchScale or 1.5)*100+.5)
    local band=scoreTop()
    TOOLBAR_BOTTOM={[percent]=.05}
    boot(true)
    flushLayout()
    assert(band>.1 and math.abs(scoreTop()-.05-4/UIParent:GetHeight())<.0001,"scores start right below the toolbar when the app says where it ends")
    TOOLBAR_BOTTOM={[percent+1]=.05}
    boot(true)
    flushLayout()
    assert(math.abs(scoreTop()-band)<.0001,"an interface size without a known toolbar keeps the band")
    TOOLBAR_BOTTOM=nil
    boot(true)
    flushLayout()
end
-- Forever keeps Classic's keyring, as bag -1, beside Retail's reagent bag.
KEYRING_CONTAINER=-1
local stockSlots,stockItem=C_Container.GetContainerNumSlots,C_Container.GetContainerItemInfo
local keyCount=1
C_Container.GetContainerNumSlots=function(bag) if bag==-1 then return 32 end return stockSlots(bag) end
C_Container.GetContainerItemInfo=function(bag,slot)
    if bag==-1 then return slot<=keyCount and {itemID=600} or nil end
    return stockItem(bag,slot)
end
ContainerFrame1.id=0
ContainerFrame1:Show()
UpdateContainerFrameAnchors()
local keys,allBags=objects.WeHavePhonesTouchKeys,objects.WeHavePhonesTouchAllBags
assert(objects.WeHavePhonesTouchBag5 and keys.visible and keys.point[2]>=allBags.point[2]+54
    and objects.WeHavePhonesTouchInventory:GetWidth()>=keys.point[2]+54,"Forever's Keys page sits after All")
-- Forever never opens its keyring while it is empty. Bags stay on screen instead.
IsBagOpen=function() return false end
ContainerFrame1.bags={}
keys.scripts.OnClick()
assert(ContainerFrameCombinedBags.visible,"a keyring that does not open falls back to every bag")
IsBagOpen,ContainerFrame1.bags=nil,nil
CloseAllBags()
keyCount=0
ContainerFrame1:Show()
UpdateContainerFrameAnchors()
assert(not keys.visible,"an empty keyring has no Keys page")
CloseAllBags()
C_Container.GetContainerNumSlots,C_Container.GetContainerItemInfo=stockSlots,stockItem
KEYRING_CONTAINER=nil
-- Forever's Social window is SocialUIFrame, with side tabs past its right edge.
SocialUIFrame=CreateFrame("Frame","SocialUIFrame",UIParent)
SocialUIFrame:SetSize(385,424)
SocialUIFrame:SetPoint("TOPLEFT",UIParent,"TOPLEFT",0,0)
local socialTabs=CreateFrame("Frame",nil,SocialUIFrame)
socialTabs:Show()
function socialTabs:GetRight() local right=SocialUIFrame:GetRight() return right and right+55 end
function SocialUIFrame:GetChildren() return socialTabs end
SocialUIFrame:Show()
ContainerFrame1.id=0
ContainerFrame1:Show()
UpdateContainerFrameAnchors()
local socialLeft,_,socialWidth=topRect(SocialUIFrame)
local socialScale=SocialUIFrame:GetEffectiveScale()/UIParent:GetEffectiveScale()
assert(SocialUIFrame.point[3]=="CENTER","Forever's Social window is fitted like other windows")
assert(topRect(ContainerFrame1)>=socialLeft+socialWidth+55*socialScale,"bags stay clear of Forever's Social side tabs")
SocialUIFrame:Hide()
CloseAllBags()
boot(false)
assert(MicroMenu.visible and ObjectiveTrackerFrame.point[3]=="TOPRIGHT","Forever restores its stock HUD on opt-out")
assert(editModeCalls==0,"Forever's Edit Mode frames move, hide and restore through their Base methods")
-- A preference the player changes after touch mode set it stays, also after opt-out.
WeHavePhonesTouchDB,WeHavePhonesTouchAccount=nil,nil
values.SoftTargetInteract, values.lootUnderMouse, values.nameplateShowEnemies="0", "1", "0"
boot(true)
assert(values.SoftTargetInteract=="3" and values.lootUnderMouse=="0","touch mode sets its preferences on its first start")
values.SoftTargetInteract="0"
boot(true)
assert(values.SoftTargetInteract=="0" and values.lootUnderMouse=="0" and values.nameplateShowEnemies=="1",
    "a reload keeps the player's own preference and the rest of touch mode's")
boot(false)
assert(values.SoftTargetInteract=="0" and values.lootUnderMouse=="1" and values.nameplateShowEnemies=="0",
    "opting out keeps the player's choice and restores the others")
-- Earlier versions set the preferences at every login without recording them.
WeHavePhonesTouchDB,WeHavePhonesTouchAccount={cvars={SoftTargetInteract="0", lootUnderMouse="1"}},nil
values.SoftTargetInteract, values.lootUnderMouse="1", "0"
boot(true)
assert(values.SoftTargetInteract=="1" and values.lootUnderMouse=="0","a choice made under an earlier version stays")
boot(false)
-- WoW keeps the interface size for the whole account. A second character's login in touch
-- mode must not journal the first one's touch size, or opting out there keeps it.
WeHavePhonesTouchDB,WeHavePhonesTouchAccount=nil,nil
values.useUiScale,values.uiScale="1","0.7"
boot(true)
assert(values.uiScale=="1","touch mode sizes the interface")
WeHavePhonesTouchDB=nil
boot(true)
WeHavePhonesTouchDB=nil
boot(false)
assert(values.useUiScale=="1" and values.uiScale=="0.7","opting out on another character restores the account's size")
-- Earlier versions journaled per character. The original wins over a journaled touch value,
-- whichever character logs in first.
for _,order in ipairs({{"1","0.7"},{"0.7","1"}}) do
    WeHavePhonesTouchAccount=nil
    values.uiScale="1"
    WeHavePhonesTouchDB={cvars={uiScale=order[1],useUiScale="1"}}
    boot(true)
    WeHavePhonesTouchDB={cvars={uiScale=order[2],useUiScale="1"}}
    boot(true)
    assert(WeHavePhonesTouchDB.cvars==nil,"a character's journal moves to the account")
    boot(false)
    assert(values.uiScale=="0.7","the original size wins over a journaled touch size")
end
-- An old character journal met with touch mode off restores only a size still at touch size.
WeHavePhonesTouchAccount=nil
values.uiScale="0.8"
WeHavePhonesTouchDB={cvars={uiScale="0.7"},originalRootScale=.7}
boot(false)
assert(values.uiScale=="0.8" and WeHavePhonesTouchDB.cvars==nil and UIParent:GetScale()~=.7,"a size the player chose since stays")
-- A size the player picks in the options during touch mode stays after opt-out.
WeHavePhonesTouchDB,WeHavePhonesTouchAccount=nil,nil
boot(true)
values.uiScale="0.9"
boot(false)
assert(values.uiScale=="0.9" and values.useUiScale=="1","the player's own size stays after opt-out")
-- Touch turned off between sessions: at login Edit Mode has no layout yet, and anchoring a frame errors.
do
    local frames={ObjectiveTrackerFrame,PlayerCastingBarFrame}
    local saved={}
    boot(true)
    WeHavePhonesTouchDB.hud=WeHavePhonesTouchDB.hud or {}
    for i,object in ipairs(frames) do
        saved[i]={object.IsInitialized,object.ApplySystemAnchor}
        WeHavePhonesTouchDB.hud[object==ObjectiveTrackerFrame and "ObjectiveTrackerFrame" or "PlayerCastingBarFrame"]={points={},detached=true}
        object.IsInitialized=function() return false end
        object.ApplySystemAnchor=function() error("Edit Mode has no systemInfo at login") end
    end
    boot(false)
    assert(not next(WeHavePhonesTouchDB.hud),"opting out before login forgets the touch places")
    for i,object in ipairs(frames) do object.IsInitialized,object.ApplySystemAnchor=saved[i][1],saved[i][2] end
end
print("Touch addon PASS ("..workspaceScenarios.." window and inventory scenarios, paged actions, editing, combat and restoration)")
