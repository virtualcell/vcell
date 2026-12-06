/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.parser;

/* JJT: 0.2.2 */
import net.sourceforge.interval.ia_math.RealInterval;

class ASTExpression extends SimpleNode {
	private static final long serialVersionUID = 1531998220707728510L;
	private ASTExpression() {
		super(ExpressionParserTreeConstants.JJTEXPRESSION);
	}

	ASTExpression(int id) {
		super(id);
		if (id != ExpressionParserTreeConstants.JJTEXPRESSION) {
			System.out.println("ASTExpressionNode(), i = " + id);
		}
	}
/**
 * This method was created by a SmartGuide.
 * @return cbit.vcell.parser.Node
 * @exception java.lang.Exception The exception description.
 */
public Node copyTree() {
	ASTExpression node = new ASTExpression();
	for (int i=0;i<jjtGetNumChildren();i++){
		node.jjtAddChild(jjtGetChild(i).copyTree());
	}
	return node;	
}
/**
 * This method was created by a SmartGuide.
 * @return cbit.vcell.parser.Node
 * @exception java.lang.Exception The exception description.
 */
public Node copyTreeBinary() {
	ASTExpression node = new ASTExpression();
	for (int i=0;i<jjtGetNumChildren();i++){
		node.jjtAddChild(jjtGetChild(i).copyTreeBinary());
	}
	return node;	
}
/**
 * This method was created by a SmartGuide.
 * @return double
 * @exception java.lang.Exception The exception description.
 */
public Node differentiate(String variable) throws ExpressionException {
	return jjtGetChild(0).differentiate(variable);
}

@Override
public double evaluateConstant(boolean substituteConstants) throws ExpressionException {
	return jjtGetChild(0).evaluateConstant(substituteConstants);
}
/**
 * This method was created by a SmartGuide.
 * @return double
 * @exception java.lang.Exception The exception description.
 */
public RealInterval evaluateInterval(RealInterval intervals[]) throws ExpressionException {
	setInterval(jjtGetChild(0).evaluateInterval(intervals),intervals);
	return getInterval(intervals);
}
/**
 * This method was created by a SmartGuide.
 * @return double
 * @exception java.lang.Exception The exception description.
 */
public double evaluateVector(double values[]) throws ExpressionException {
	return jjtGetChild(0).evaluateVector(values);
}

@Override
public Node flatten(boolean substituteConstants) throws ExpressionException {
	try {
		double value = evaluateConstant(substituteConstants);
		return new ASTFloatNode(value);
	}catch (Exception e){}		

	if (jjtGetNumChildren()!=1){ 
		throw new Error("ASTExpression should have 1 child"); 
	}
	return jjtGetChild(0).flatten(substituteConstants);
}
/**
 * Insert the method's description here.
 * Creation date: (5/2/2003 2:11:37 PM)
 * @return java.lang.String
 * @param language int
 */
public String infixString(int language) {
	StringBuffer buffer = new StringBuffer();
	
	for (int i=0;i<jjtGetNumChildren();i++){
		buffer.append(jjtGetChild(i).infixString(language));
	}
	return buffer.toString();
}
/**
 * Insert the method's description here.
 * Creation date: (6/20/01 4:40:51 PM)
 * @return boolean
 */
public boolean narrow(RealInterval intervals[]) {
	throw new RuntimeException("ASTExpression.narrow(), not yet supported");
}

	public Node convertToRvachevFunction()
	{
		ASTExpression node = new ASTExpression();
		for (int i = 0; i < jjtGetNumChildren(); ++ i)
		{
			node.jjtAddChild(jjtGetChild(i).convertToRvachevFunction());
		}
		return node;
	}
}
