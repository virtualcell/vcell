/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.image;
import java.util.Arrays;
import java.util.BitSet;

import org.vcell.util.Compare;
import org.vcell.util.Matchable;
import org.vcell.util.Range;

/**
 * Insert the type's description here.
 * Creation date: (2/28/2001 10:06:01 AM)
 * @author: Ion Moraru
 */
public class DisplayPreferences implements java.io.Serializable,Matchable {
	private static final long serialVersionUID = 2022666683422948087L;
	private String colorMode;
	private org.vcell.util.Range scaleSettings;
	private int[] specialColors;
	BitSet domainValid;
	private boolean bAuto = false;
	private boolean bAllTimes = false;
	/**
	 * Set only by the v2 export pod (exports design §4.2, the Chombo bullet): the renderer masks each frame by the
	 * variable's own undefined values (NaN or the Chombo sentinel) at that frame's time, instead of by {@link #domainValid}.
	 * Transient: never on the RPC wire, so an RPC export renders as before.
	 */
	private transient boolean maskEachFrameByOwnValues = false;

/**
 * Insert the method's description here.
 * Creation date: (2/28/2001 10:13:38 AM)
 * @param colorMode java.lang.String
 * @param scaleSettingd cbit.image.Range
 */
public DisplayPreferences(String colorMode, Range scaleSettings,int[] specialColors,boolean bAuto,boolean bAllTimes) {
	this.colorMode = colorMode;
	this.scaleSettings = scaleSettings;
	this.specialColors = specialColors;
	this.bAuto = bAuto;
	this.bAllTimes = bAllTimes;
}

public DisplayPreferences(DisplayPreferences displayPreferences,BitSet domainValid){
	this(displayPreferences.colorMode,displayPreferences.scaleSettings,displayPreferences.specialColors,displayPreferences.bAuto,displayPreferences.bAllTimes);
	this.domainValid = domainValid;
}
/** Whether the renderer masks each frame by the variable's own undefined values (the v2 export pod sets it for Chombo). */
public boolean isMaskEachFrameByOwnValues() {
	return maskEachFrameByOwnValues;
}
public void setMaskEachFrameByOwnValues(boolean maskEachFrameByOwnValues) {
	this.maskEachFrameByOwnValues = maskEachFrameByOwnValues;
}
public boolean isAuto() {
	return bAuto;
}
public boolean isAlltimes() {
	return bAllTimes;
}
public BitSet getDomainValid(){
	return domainValid;
}
public int[] getSpecialColors(){
	return specialColors;
}
public boolean isGrayScale(){
	if(colorMode.equals(DisplayAdapterService.GRAY) && (specialColors == null || DisplayPreferences.isGrayScale(specialColors))){
		return true;
	}
	return false;
}
/**
 * Insert the method's description here.
 * Creation date: (4/2/2001 1:26:25 AM)
 * @return boolean
 * @param object java.lang.Object
 */
public boolean equals(Object object) {
	if (object instanceof DisplayPreferences) {
		DisplayPreferences displayPreferences = (DisplayPreferences)object;
		if (
			colorMode.equals(displayPreferences.getColorMode()) &&
			Compare.isEqualOrNull(scaleSettings, displayPreferences.getScaleSettings()) &&
			Arrays.equals(specialColors, displayPreferences.getSpecialColors()) &&
			((domainValid == null && displayPreferences.getDomainValid() == null) || domainValid.equals(displayPreferences.getDomainValid()))
		) {
			return true;
		}
	}
	return false;
}


/**
 * Insert the method's description here.
 * Creation date: (2/28/2001 11:25:08 AM)
 * @return java.lang.String
 */
public String getColorMode() {
	return colorMode;
}


/**
 * Insert the method's description here.
 * Creation date: (2/28/2001 11:25:39 AM)
 * @return cbit.image.Range
 */
public Range getScaleSettings() {
	return scaleSettings;
}


/**
 * Insert the method's description here.
 * Creation date: (4/2/2001 4:33:23 PM)
 * @return int
 */
public int hashCode() {
	return toString().hashCode();
}

/**
 * Insert the method's description here.
 * Creation date: (4/2/2001 4:23:04 PM)
 * @return java.lang.String
 */
public String toString() {
	return "DisplayPreferences [colorMode: " + colorMode + ", scaleSettings: " + scaleSettings + "]";
}

public static boolean isGrayScale(int[] argbData){
	for (int i = 0; i < argbData.length; i++) {
		if((argbData[i]&0x000000FF) != ((argbData[i]>>8)&0x000000FF) ||
			(argbData[i]&0x000000FF) != ((argbData[i]>>16)&0x000000FF)){
			return false;
		}
		
	}
	return true;
}

@Override
public boolean compareEqual(Matchable obj) {
	return equals(obj);
}
}
